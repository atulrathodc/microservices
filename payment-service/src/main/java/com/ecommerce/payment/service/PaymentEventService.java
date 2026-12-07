package com.ecommerce.payment.service;

import com.ecommerce.events.EventEnvelope;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.PaymentEvents;
import com.ecommerce.payment.eventstore.PaymentEventEntity;
import com.ecommerce.payment.eventstore.PaymentEventRepository;
import com.ecommerce.payment.readmodel.PaymentViewEntity;
import com.ecommerce.payment.readmodel.PaymentViewRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentEventService {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventService.class);
    private static final String IDEMPOTENCY_PREFIX = "payment:idempotency:";

    private final PaymentEventRepository eventRepository;
    private final PaymentViewRepository viewRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final StringRedisTemplate redisTemplate;
    private final StripeGatewayClient stripeGatewayClient;
    private final ObjectMapper objectMapper;
    private final TransactionOperations tx;

    private final Counter paymentsProcessedCounter;
    private final Counter paymentsFailedCounter;
    private final Counter eventsAppendedCounter;

    @Autowired
    public PaymentEventService(
            PaymentEventRepository eventRepository,
            PaymentViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            StripeGatewayClient stripeGatewayClient,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            PlatformTransactionManager transactionManager
    ) {
        this(eventRepository, viewRepository, kafkaTemplate, redisTemplate, stripeGatewayClient, objectMapper, meterRegistry,
                new TransactionTemplate(transactionManager));
    }

    public PaymentEventService(
            PaymentEventRepository eventRepository,
            PaymentViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            StripeGatewayClient stripeGatewayClient,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry
    ) {
        this(eventRepository, viewRepository, kafkaTemplate, redisTemplate, stripeGatewayClient, objectMapper, meterRegistry,
                TransactionOperations.withoutTransaction());
    }

    private PaymentEventService(
            PaymentEventRepository eventRepository,
            PaymentViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            StripeGatewayClient stripeGatewayClient,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            TransactionOperations tx
    ) {
        this.eventRepository = eventRepository;
        this.viewRepository = viewRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.redisTemplate = redisTemplate;
        this.stripeGatewayClient = stripeGatewayClient;
        this.objectMapper = objectMapper;
        this.tx = tx;

        this.paymentsProcessedCounter = Counter.builder("ecommerce_payments_processed_total")
                .description("Total payments processed successfully via Stripe")
                .register(meterRegistry);
        this.paymentsFailedCounter = Counter.builder("ecommerce_payments_failed_total")
                .description("Total failed Stripe payments")
                .register(meterRegistry);
        this.eventsAppendedCounter = Counter.builder("ecommerce_events_appended_total")
                .tag("service", "payment-service")
                .description("Total domain events appended to Payment Event Store")
                .register(meterRegistry);
    }

    public void processPaymentForOrder(String orderId, BigDecimal amount, String paymentMethod) {
        // Redis-backed idempotency guard to prevent duplicate Stripe charges
        try {
            Boolean acquired = redisTemplate.opsForValue()
                    .setIfAbsent(IDEMPOTENCY_PREFIX + orderId, "LOCKED", Duration.ofHours(1));
            if (Boolean.FALSE.equals(acquired)) {
                log.info("Skipping duplicate payment request for order {} (Redis idempotency lock)", orderId);
                return;
            }
        } catch (Exception e) {
            log.warn("Redis idempotency check failed for order {}, falling back to DB check: {}", orderId, e.getMessage());
        }

        if (viewRepository.findByOrderId(orderId).isPresent()) {
            log.info("Payment already recorded in H2 for order {}", orderId);
            return;
        }

        String paymentId = "PAY-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Instant now = Instant.now();

        StripeGatewayClient.ChargeResult result = stripeGatewayClient.charge(orderId, amount, paymentMethod);

        String messageToPublish = tx.execute(status -> {
            if (viewRepository.findByOrderId(orderId).isPresent()) {
                return null;
            }

            PaymentViewEntity view = new PaymentViewEntity();
            view.setPaymentId(paymentId);
            view.setOrderId(orderId);
            view.setAmount(amount);
            view.setPaymentMethod(paymentMethod);
            view.setProcessedAt(now);

            if (!result.succeeded()) {
                String reason = result.failureReason() != null ? result.failureReason() : "Stripe charge failed";
                view.setStatus("FAILED");
                view.setFailureReason(reason);
                viewRepository.save(view);

                PaymentEvents.PaymentFailed payload = new PaymentEvents.PaymentFailed(
                        paymentId, orderId, amount, paymentMethod, reason
                );
                paymentsFailedCounter.increment();
                log.warn("Stripe payment FAILED [{}] for order {}: {}", result.mode(), orderId, reason);
                return appendEvent(paymentId, PaymentEvents.PAYMENT_FAILED, 1L, payload);
            } else {
                String txnRef = result.paymentIntentId();
                view.setStatus("SUCCEEDED");
                view.setTransactionRef(txnRef);
                viewRepository.save(view);

                PaymentEvents.PaymentProcessed payload = new PaymentEvents.PaymentProcessed(
                        paymentId, orderId, amount, paymentMethod, txnRef
                );
                paymentsProcessedCounter.increment();
                log.info("Stripe payment SUCCEEDED [{}] for order {} with PaymentIntent {}", result.mode(), orderId, txnRef);
                return appendEvent(paymentId, PaymentEvents.PAYMENT_PROCESSED, 1L, payload);
            }
        });

        if (messageToPublish != null) {
            kafkaTemplate.send(KafkaTopics.PAYMENT_EVENTS, orderId, messageToPublish);
        }
    }

    public List<PaymentViewEntity> getAllPayments() {
        return viewRepository.findAllByOrderByProcessedAtDesc();
    }

    public Optional<PaymentViewEntity> getByOrderId(String orderId) {
        return viewRepository.findByOrderId(orderId);
    }

    public List<PaymentEventEntity> getEventsForPayment(String paymentId) {
        return eventRepository.findByAggregateIdOrderByVersionAsc(paymentId);
    }

    private String appendEvent(String paymentId, String eventType, long version, Object payloadObj) {
        try {
            String payloadJson = objectMapper.writeValueAsString(payloadObj);
            EventEnvelope envelope = EventEnvelope.of(paymentId, "Payment", eventType, version, payloadJson);
            PaymentEventEntity entity = new PaymentEventEntity(
                    envelope.eventId(),
                    envelope.aggregateId(),
                    envelope.eventType(),
                    envelope.version(),
                    envelope.occurredAt(),
                    envelope.payload()
            );
            eventRepository.save(entity);
            eventsAppendedCounter.increment();
            return objectMapper.writeValueAsString(envelope);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to append payment event", e);
        }
    }
}
