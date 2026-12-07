package com.ecommerce.order.service;

import com.ecommerce.events.EventEnvelope;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderEvents;
import com.ecommerce.events.OrderItemDto;
import com.ecommerce.order.domain.OrderAggregate;
import com.ecommerce.order.eventstore.OrderEventEntity;
import com.ecommerce.order.eventstore.OrderEventRepository;
import com.ecommerce.order.readmodel.OrderViewEntity;
import com.ecommerce.order.readmodel.OrderViewRepository;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderEventService {

    private static final Logger log = LoggerFactory.getLogger(OrderEventService.class);
    private static final String CACHE_ORDER_PREFIX = "orders:id:";
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private record PendingKafkaEvent(String key, String payload) {}
    private record OrderTxResult(OrderViewEntity view, List<PendingKafkaEvent> events) {}

    private final OrderEventRepository eventRepository;
    private final OrderViewRepository viewRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final StringRedisTemplate redisTemplate;
    private final RedisCartService cartService;
    private final ObjectMapper objectMapper;
    private final TransactionOperations tx;

    private final Counter ordersCreatedCounter;
    private final Counter ordersConfirmedCounter;
    private final Counter ordersCancelledCounter;
    private final Counter eventsAppendedCounter;

    @Autowired
    public OrderEventService(
            OrderEventRepository eventRepository,
            OrderViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            RedisCartService cartService,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            PlatformTransactionManager transactionManager
    ) {
        this(eventRepository, viewRepository, kafkaTemplate, redisTemplate, cartService, objectMapper, meterRegistry,
                new TransactionTemplate(transactionManager));
    }

    public OrderEventService(
            OrderEventRepository eventRepository,
            OrderViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            RedisCartService cartService,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry
    ) {
        this(eventRepository, viewRepository, kafkaTemplate, redisTemplate, cartService, objectMapper, meterRegistry,
                TransactionOperations.withoutTransaction());
    }

    private OrderEventService(
            OrderEventRepository eventRepository,
            OrderViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            RedisCartService cartService,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            TransactionOperations tx
    ) {
        this.eventRepository = eventRepository;
        this.viewRepository = viewRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.redisTemplate = redisTemplate;
        this.cartService = cartService;
        this.objectMapper = objectMapper;
        this.tx = tx;

        this.ordersCreatedCounter = Counter.builder("ecommerce_orders_created_total")
                .description("Total orders created")
                .register(meterRegistry);
        this.ordersConfirmedCounter = Counter.builder("ecommerce_orders_confirmed_total")
                .description("Total orders confirmed after inventory and payment")
                .register(meterRegistry);
        this.ordersCancelledCounter = Counter.builder("ecommerce_orders_cancelled_total")
                .description("Total orders cancelled")
                .register(meterRegistry);
        this.eventsAppendedCounter = Counter.builder("ecommerce_events_appended_total")
                .tag("service", "order-service")
                .description("Total domain events appended to Order Event Store")
                .register(meterRegistry);
    }

    public OrderViewEntity createOrder(
            String customerName,
            String customerEmail,
            String shippingAddress,
            String paymentMethod,
            List<OrderItemDto> items,
            String sessionId
    ) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one item");
        }
        String orderId = "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        BigDecimal total = items.stream()
                .map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        OrderEvents.OrderCreated payload = new OrderEvents.OrderCreated(
                orderId, customerName, customerEmail, shippingAddress, paymentMethod, items, total
        );

        OrderTxResult result = tx.execute(status -> {
            List<PendingKafkaEvent> pending = new ArrayList<>();
            pending.add(appendEvent(orderId, OrderEvents.ORDER_CREATED, 1L, payload));
            ordersCreatedCounter.increment();
            OrderViewEntity view = syncProjection(orderId);
            return new OrderTxResult(view, pending);
        });

        finishTx(result);
        if (sessionId != null && !sessionId.isBlank()) {
            cartService.clearCart(sessionId);
        }
        return result != null ? result.view() : null;
    }

    public void handleStockReserved(String orderId) {
        OrderTxResult result = tx.execute(status -> {
            OrderAggregate agg = loadAggregate(orderId);
            if (agg.getStatus() != OrderAggregate.Status.PENDING) {
                return null;
            }
            OrderEvents.OrderStockReserved payload = new OrderEvents.OrderStockReserved(
                    orderId, agg.getTotalAmount(), agg.getPaymentMethod(), agg.getCustomerEmail()
            );
            List<PendingKafkaEvent> pending = new ArrayList<>();
            pending.add(appendEvent(orderId, OrderEvents.ORDER_STOCK_RESERVED, agg.getVersion() + 1, payload));
            OrderViewEntity view = syncProjection(orderId);
            return new OrderTxResult(view, pending);
        });
        finishTx(result);
    }

    public void handleStockReservationFailed(String orderId, String reason) {
        OrderTxResult result = tx.execute(status -> {
            OrderAggregate agg = loadAggregate(orderId);
            if (agg.getStatus() == OrderAggregate.Status.CANCELLED) {
                return null;
            }
            OrderEvents.OrderCancelled payload = new OrderEvents.OrderCancelled(
                    orderId, "Inventory error: " + reason, false, agg.getItems()
            );
            List<PendingKafkaEvent> pending = new ArrayList<>();
            pending.add(appendEvent(orderId, OrderEvents.ORDER_CANCELLED, agg.getVersion() + 1, payload));
            ordersCancelledCounter.increment();
            OrderViewEntity view = syncProjection(orderId);
            return new OrderTxResult(view, pending);
        });
        finishTx(result);
    }

    public void handlePaymentProcessed(String orderId, String paymentId, String transactionRef) {
        OrderTxResult result = tx.execute(status -> {
            OrderAggregate agg = loadAggregate(orderId);
            if (agg.getStatus() == OrderAggregate.Status.CONFIRMED || agg.getStatus() == OrderAggregate.Status.CANCELLED) {
                return null;
            }
            long v1 = agg.getVersion() + 1;
            List<PendingKafkaEvent> pending = new ArrayList<>();
            pending.add(appendEvent(orderId, OrderEvents.ORDER_PAYMENT_SUCCEEDED, v1,
                    new OrderEvents.OrderPaymentSucceeded(orderId, paymentId, transactionRef)));
            pending.add(appendEvent(orderId, OrderEvents.ORDER_CONFIRMED, v1 + 1,
                    new OrderEvents.OrderConfirmed(orderId)));
            ordersConfirmedCounter.increment();
            OrderViewEntity view = syncProjection(orderId);
            return new OrderTxResult(view, pending);
        });
        finishTx(result);
    }

    public void handlePaymentFailed(String orderId, String reason) {
        OrderTxResult result = tx.execute(status -> {
            OrderAggregate agg = loadAggregate(orderId);
            if (agg.getStatus() == OrderAggregate.Status.CANCELLED) {
                return null;
            }
            long v1 = agg.getVersion() + 1;
            List<PendingKafkaEvent> pending = new ArrayList<>();
            pending.add(appendEvent(orderId, OrderEvents.ORDER_PAYMENT_FAILED, v1,
                    new OrderEvents.OrderPaymentFailed(orderId, reason)));
            pending.add(appendEvent(orderId, OrderEvents.ORDER_CANCELLED, v1 + 1,
                    new OrderEvents.OrderCancelled(orderId, "Payment failed: " + reason, agg.isStockReserved(), agg.getItems())));
            ordersCancelledCounter.increment();
            OrderViewEntity view = syncProjection(orderId);
            return new OrderTxResult(view, pending);
        });
        finishTx(result);
    }

    public OrderViewEntity shipOrder(String orderId) {
        OrderTxResult result = tx.execute(status -> {
            OrderAggregate agg = loadAggregate(orderId);
            if (agg.getStatus() != OrderAggregate.Status.CONFIRMED) {
                throw new IllegalStateException("Only CONFIRMED orders can be shipped. Current status: " + agg.getStatus());
            }
            String tracking = "TRK-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();
            List<PendingKafkaEvent> pending = new ArrayList<>();
            pending.add(appendEvent(orderId, OrderEvents.ORDER_SHIPPED, agg.getVersion() + 1,
                    new OrderEvents.OrderShipped(orderId, tracking)));
            OrderViewEntity view = syncProjection(orderId);
            return new OrderTxResult(view, pending);
        });
        finishTx(result);
        return result != null ? result.view() : null;
    }

    public OrderViewEntity cancelOrder(String orderId, String reason) {
        OrderTxResult result = tx.execute(status -> {
            OrderAggregate agg = loadAggregate(orderId);
            if (agg.getStatus() == OrderAggregate.Status.SHIPPED || agg.getStatus() == OrderAggregate.Status.CANCELLED) {
                throw new IllegalStateException("Cannot cancel order in status: " + agg.getStatus());
            }
            List<PendingKafkaEvent> pending = new ArrayList<>();
            pending.add(appendEvent(orderId, OrderEvents.ORDER_CANCELLED, agg.getVersion() + 1,
                    new OrderEvents.OrderCancelled(orderId, reason, agg.isStockReserved(), agg.getItems())));
            ordersCancelledCounter.increment();
            OrderViewEntity view = syncProjection(orderId);
            return new OrderTxResult(view, pending);
        });
        finishTx(result);
        return result != null ? result.view() : null;
    }

    public List<OrderViewEntity> getAllOrders() {
        return viewRepository.findAllByOrderByCreatedAtDesc();
    }

    public Optional<OrderViewEntity> getOrderById(String orderId) {
        String key = CACHE_ORDER_PREFIX + orderId;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return Optional.of(objectMapper.readValue(cached, OrderViewEntity.class));
            }
        } catch (Exception e) {
            log.warn("Redis read failed for {}: {}", key, e.getMessage());
        }

        Optional<OrderViewEntity> view = viewRepository.findById(orderId);
        view.ifPresent(this::cacheOrder);
        return view;
    }

    public List<OrderEventEntity> getEventsForOrder(String orderId) {
        return eventRepository.findByAggregateIdOrderByVersionAsc(orderId);
    }

    public List<OrderEventEntity> getRecentEvents() {
        return eventRepository.findTop50ByOrderByOccurredAtDesc();
    }

    public OrderAggregate loadAggregate(String orderId) {
        List<OrderEventEntity> events = eventRepository.findByAggregateIdOrderByVersionAsc(orderId);
        if (events.isEmpty()) {
            throw new IllegalArgumentException("Order not found: " + orderId);
        }
        return OrderAggregate.rehydrate(events, objectMapper);
    }

    private void finishTx(OrderTxResult result) {
        if (result == null) return;
        cacheOrder(result.view());
        publishAll(result.events());
    }

    private OrderViewEntity syncProjection(String orderId) {
        List<OrderEventEntity> events = eventRepository.findByAggregateIdOrderByVersionAsc(orderId);
        OrderAggregate agg = OrderAggregate.rehydrate(events, objectMapper);
        OrderViewEntity view = viewRepository.findById(orderId).orElseGet(OrderViewEntity::new);
        Instant now = Instant.now();
        view.setOrderId(agg.getOrderId());
        view.setCustomerName(agg.getCustomerName());
        view.setCustomerEmail(agg.getCustomerEmail());
        view.setShippingAddress(agg.getShippingAddress());
        view.setPaymentMethod(agg.getPaymentMethod());
        try {
            view.setItemsJson(objectMapper.writeValueAsString(agg.getItems()));
        } catch (Exception e) {
            view.setItemsJson("[]");
        }
        view.setTotalAmount(agg.getTotalAmount());
        view.setStatus(agg.getStatus().name());
        view.setPaymentId(agg.getPaymentId());
        view.setTransactionRef(agg.getTransactionRef());
        view.setTrackingNumber(agg.getTrackingNumber());
        view.setCancellationReason(agg.getCancellationReason());
        view.setVersion(agg.getVersion());
        if (view.getCreatedAt() == null) {
            view.setCreatedAt(events.get(0).getOccurredAt());
        }
        view.setUpdatedAt(now);
        return viewRepository.save(view);
    }

    private void cacheOrder(OrderViewEntity view) {
        try {
            redisTemplate.opsForValue().set(CACHE_ORDER_PREFIX + view.getOrderId(), objectMapper.writeValueAsString(view), CACHE_TTL);
        } catch (Exception e) {
            log.warn("Redis cache write failed for order {}: {}", view.getOrderId(), e.getMessage());
        }
    }

    private PendingKafkaEvent appendEvent(String aggregateId, String eventType, long version, Object payloadObj) {
        try {
            String payloadJson = objectMapper.writeValueAsString(payloadObj);
            EventEnvelope envelope = EventEnvelope.of(aggregateId, "Order", eventType, version, payloadJson);
            OrderEventEntity entity = new OrderEventEntity(
                    envelope.eventId(),
                    envelope.aggregateId(),
                    envelope.eventType(),
                    envelope.version(),
                    envelope.occurredAt(),
                    envelope.payload()
            );
            eventRepository.save(entity);
            eventsAppendedCounter.increment();
            return new PendingKafkaEvent(aggregateId, objectMapper.writeValueAsString(envelope));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to append order event", e);
        }
    }

    private void publishAll(List<PendingKafkaEvent> pending) {
        for (PendingKafkaEvent msg : pending) {
            kafkaTemplate.send(KafkaTopics.ORDER_EVENTS, msg.key(), msg.payload());
        }
    }
}
