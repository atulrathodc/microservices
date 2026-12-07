package com.ecommerce.payment.service;

import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.PaymentEvents;
import com.ecommerce.payment.eventstore.PaymentEventRepository;
import com.ecommerce.payment.readmodel.PaymentViewEntity;
import com.ecommerce.payment.readmodel.PaymentViewRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DataJpaTest
class PaymentEventServiceTest {

    @Autowired
    private PaymentEventRepository eventRepository;

    @Autowired
    private PaymentViewRepository viewRepository;

    private KafkaTemplate<String, String> kafkaTemplate;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private SimpleMeterRegistry meterRegistry;
    private PaymentEventService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        StripeGatewayClient stripeClient = new StripeGatewayClient("", "usd");
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        meterRegistry = new SimpleMeterRegistry();
        service = new PaymentEventService(eventRepository, viewRepository, kafkaTemplate, redisTemplate, stripeClient, mapper, meterRegistry);
    }

    @Test
    void processesStripeVisaTestCardAndPublishesEvent() {
        service.processPaymentForOrder("ORD-PAY1", new BigDecimal("250.00"), "pm_card_visa");

        PaymentViewEntity view = viewRepository.findByOrderId("ORD-PAY1").orElseThrow();
        assertThat(view.getStatus()).isEqualTo("SUCCEEDED");
        assertThat(view.getTransactionRef()).startsWith("pi_");
        assertThat(eventRepository.findByAggregateIdOrderByVersionAsc(view.getPaymentId())).hasSize(1);
        assertThat(meterRegistry.counter("ecommerce_payments_processed_total").count()).isEqualTo(1.0);
        verify(kafkaTemplate).send(eq(KafkaTopics.PAYMENT_EVENTS), eq("ORD-PAY1"), contains(PaymentEvents.PAYMENT_PROCESSED));
    }

    @Test
    void failsStripeDeclinedTestCardAndPublishesPaymentFailed() {
        service.processPaymentForOrder("ORD-PAY2", new BigDecimal("120.00"), "pm_card_chargeDeclinedInsufficientFunds");

        PaymentViewEntity view = viewRepository.findByOrderId("ORD-PAY2").orElseThrow();
        assertThat(view.getStatus()).isEqualTo("FAILED");
        assertThat(view.getFailureReason()).contains("insufficient funds");
        assertThat(meterRegistry.counter("ecommerce_payments_failed_total").count()).isEqualTo(1.0);
        verify(kafkaTemplate).send(eq(KafkaTopics.PAYMENT_EVENTS), eq("ORD-PAY2"), contains(PaymentEvents.PAYMENT_FAILED));
    }

    @Test
    void redisIdempotencyLockPreventsDuplicatePaymentProcessing() {
        when(valueOps.setIfAbsent(eq("payment:idempotency:ORD-DUP"), eq("LOCKED"), any(Duration.class)))
                .thenReturn(false);

        service.processPaymentForOrder("ORD-DUP", new BigDecimal("99.00"), "pm_card_visa");

        assertThat(viewRepository.findByOrderId("ORD-DUP")).isEmpty();
        verifyNoInteractions(kafkaTemplate);
    }
}
