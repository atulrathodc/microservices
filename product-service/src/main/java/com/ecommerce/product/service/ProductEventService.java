package com.ecommerce.product.service;

import com.ecommerce.events.EventEnvelope;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderItemDto;
import com.ecommerce.events.ProductEvents;
import com.ecommerce.product.domain.ProductAggregate;
import com.ecommerce.product.eventstore.ProductEventEntity;
import com.ecommerce.product.eventstore.ProductEventRepository;
import com.ecommerce.product.readmodel.ProductViewEntity;
import com.ecommerce.product.readmodel.ProductViewRepository;
import com.fasterxml.jackson.core.type.TypeReference;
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
public class ProductEventService {

    private static final Logger log = LoggerFactory.getLogger(ProductEventService.class);
    private static final String CACHE_ALL_PRODUCTS = "products:all";
    private static final String CACHE_PRODUCT_PREFIX = "products:id:";
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private record PendingKafkaEvent(String key, String payload) {}
    private record StockBatchResult(List<PendingKafkaEvent> events, List<String> affectedProductIds, String failureReason) {}

    private final ProductEventRepository eventRepository;
    private final ProductViewRepository viewRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final TransactionOperations tx;

    private final Counter eventsAppendedCounter;
    private final Counter stockReservedCounter;
    private final Counter stockReservationFailedCounter;
    private final Counter redisCacheHitCounter;
    private final Counter redisCacheMissCounter;

    @Autowired
    public ProductEventService(
            ProductEventRepository eventRepository,
            ProductViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            PlatformTransactionManager transactionManager
    ) {
        this(eventRepository, viewRepository, kafkaTemplate, redisTemplate, objectMapper, meterRegistry,
                new TransactionTemplate(transactionManager));
    }

    public ProductEventService(
            ProductEventRepository eventRepository,
            ProductViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry
    ) {
        this(eventRepository, viewRepository, kafkaTemplate, redisTemplate, objectMapper, meterRegistry,
                TransactionOperations.withoutTransaction());
    }

    private ProductEventService(
            ProductEventRepository eventRepository,
            ProductViewRepository viewRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            TransactionOperations tx
    ) {
        this.eventRepository = eventRepository;
        this.viewRepository = viewRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.tx = tx;

        this.eventsAppendedCounter = Counter.builder("ecommerce_events_appended_total")
                .tag("service", "product-service")
                .description("Total domain events appended to the Product Event Store")
                .register(meterRegistry);
        this.stockReservedCounter = Counter.builder("ecommerce_inventory_reserved_total")
                .description("Total successful inventory reservations")
                .register(meterRegistry);
        this.stockReservationFailedCounter = Counter.builder("ecommerce_inventory_reservation_failed_total")
                .description("Total failed inventory reservations")
                .register(meterRegistry);
        this.redisCacheHitCounter = Counter.builder("ecommerce_redis_cache_hits_total")
                .tag("service", "product-service")
                .description("Redis cache hits in product-service")
                .register(meterRegistry);
        this.redisCacheMissCounter = Counter.builder("ecommerce_redis_cache_misses_total")
                .tag("service", "product-service")
                .description("Redis cache misses in product-service")
                .register(meterRegistry);
    }

    public ProductViewEntity createProduct(String name, String description, String category, BigDecimal price, int initialStock, String imageUrl) {
        String productId = "PROD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ProductEvents.ProductCreated payload = new ProductEvents.ProductCreated(
                productId, name, description, category, price, initialStock, imageUrl
        );

        List<PendingKafkaEvent> pending = new ArrayList<>();
        ProductViewEntity view = tx.execute(status -> {
            pending.add(appendEvent(productId, ProductEvents.PRODUCT_CREATED, 1L, payload));
            ProductViewEntity entity = new ProductViewEntity(
                    productId, name, description, category, price, initialStock, imageUrl, 1L, Instant.now()
            );
            return viewRepository.save(entity);
        });

        publishAll(pending);
        evictCache(productId);
        return view;
    }

    public ProductViewEntity adjustStock(String productId, int delta, String reason) {
        List<PendingKafkaEvent> pending = new ArrayList<>();
        ProductViewEntity view = tx.execute(status -> adjustStockInTx(productId, delta, reason, pending));

        publishAll(pending);
        evictCache(productId);
        return view;
    }

    public void reserveStockForOrder(String orderId, List<OrderItemDto> items) {
        StockBatchResult result = tx.execute(status -> {
            for (OrderItemDto item : items) {
                List<ProductEventEntity> events = eventRepository.findByAggregateIdOrderByVersionAsc(item.productId());
                if (events.isEmpty()) {
                    return new StockBatchResult(List.of(), List.of(), "Product not found: " + item.productId());
                }
                ProductAggregate aggregate = ProductAggregate.rehydrate(events, objectMapper);
                if (aggregate.getStock() < item.quantity()) {
                    return new StockBatchResult(
                            List.of(),
                            List.of(),
                            "Insufficient stock for " + aggregate.getName() + " (requested " + item.quantity() + ", available " + aggregate.getStock() + ")"
                    );
                }
            }

            List<PendingKafkaEvent> pending = new ArrayList<>();
            List<String> productIds = new ArrayList<>();
            for (OrderItemDto item : items) {
                adjustStockInTx(item.productId(), -item.quantity(), "Reserved for order " + orderId, pending);
                productIds.add(item.productId());
            }
            return new StockBatchResult(pending, productIds, null);
        });

        if (result == null) {
            return;
        }
        if (result.failureReason() != null) {
            publishReservationFailed(orderId, result.failureReason());
            return;
        }

        publishAll(result.events());
        result.affectedProductIds().forEach(this::evictCache);

        ProductEvents.StockReserved reserved = new ProductEvents.StockReserved(orderId, items);
        publishSagaEvent(orderId, ProductEvents.STOCK_RESERVED, reserved);
        stockReservedCounter.increment();
        log.info("Reserved stock for order {}", orderId);
    }

    public void releaseStockForOrder(String orderId, List<OrderItemDto> items, String reason) {
        if (items == null || items.isEmpty()) return;

        StockBatchResult result = tx.execute(status -> {
            List<PendingKafkaEvent> pending = new ArrayList<>();
            List<String> productIds = new ArrayList<>();
            for (OrderItemDto item : items) {
                List<ProductEventEntity> events = eventRepository.findByAggregateIdOrderByVersionAsc(item.productId());
                if (!events.isEmpty()) {
                    adjustStockInTx(item.productId(), item.quantity(), "Released for cancelled order " + orderId + ": " + reason, pending);
                    productIds.add(item.productId());
                }
            }
            return new StockBatchResult(pending, productIds, null);
        });

        if (result != null) {
            publishAll(result.events());
            result.affectedProductIds().forEach(this::evictCache);
        }

        ProductEvents.StockReleased released = new ProductEvents.StockReleased(orderId, items, reason);
        publishSagaEvent(orderId, ProductEvents.STOCK_RELEASED, released);
        log.info("Released stock for cancelled order {}", orderId);
    }

    public List<ProductViewEntity> getAllProducts() {
        try {
            String cached = redisTemplate.opsForValue().get(CACHE_ALL_PRODUCTS);
            if (cached != null) {
                redisCacheHitCounter.increment();
                return objectMapper.readValue(cached, new TypeReference<>() {});
            }
        } catch (Exception e) {
            log.warn("Redis read failed for {}, falling back to H2: {}", CACHE_ALL_PRODUCTS, e.getMessage());
        }

        redisCacheMissCounter.increment();
        List<ProductViewEntity> products = viewRepository.findAll();
        try {
            redisTemplate.opsForValue().set(CACHE_ALL_PRODUCTS, objectMapper.writeValueAsString(products), CACHE_TTL);
        } catch (Exception e) {
            log.warn("Redis write failed for {}: {}", CACHE_ALL_PRODUCTS, e.getMessage());
        }
        return products;
    }

    public Optional<ProductViewEntity> getProductById(String productId) {
        String key = CACHE_PRODUCT_PREFIX + productId;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                redisCacheHitCounter.increment();
                return Optional.of(objectMapper.readValue(cached, ProductViewEntity.class));
            }
        } catch (Exception e) {
            log.warn("Redis read failed for {}: {}", key, e.getMessage());
        }

        redisCacheMissCounter.increment();
        Optional<ProductViewEntity> product = viewRepository.findById(productId);
        product.ifPresent(p -> {
            try {
                redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(p), CACHE_TTL);
            } catch (Exception e) {
                log.warn("Redis write failed for {}: {}", key, e.getMessage());
            }
        });
        return product;
    }

    public List<ProductEventEntity> getEventsForProduct(String productId) {
        return eventRepository.findByAggregateIdOrderByVersionAsc(productId);
    }

    public List<ProductEventEntity> getRecentEvents() {
        return eventRepository.findTop50ByOrderByOccurredAtDesc();
    }

    public ProductAggregate loadAggregate(String productId) {
        List<ProductEventEntity> events = eventRepository.findByAggregateIdOrderByVersionAsc(productId);
        if (events.isEmpty()) {
            throw new IllegalArgumentException("Product not found: " + productId);
        }
        return ProductAggregate.rehydrate(events, objectMapper);
    }

    private ProductViewEntity adjustStockInTx(String productId, int delta, String reason, List<PendingKafkaEvent> pending) {
        ProductAggregate aggregate = loadAggregate(productId);
        int updatedStock = aggregate.getStock() + delta;
        if (updatedStock < 0) {
            throw new IllegalArgumentException("Insufficient stock for product " + productId + ". Available: " + aggregate.getStock());
        }

        long nextVersion = aggregate.getVersion() + 1;
        ProductEvents.StockAdjusted payload = new ProductEvents.StockAdjusted(productId, delta, reason);
        pending.add(appendEvent(productId, ProductEvents.STOCK_ADJUSTED, nextVersion, payload));

        ProductViewEntity view = viewRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product view not found: " + productId));
        view.setStock(updatedStock);
        view.setVersion(nextVersion);
        view.setUpdatedAt(Instant.now());
        return viewRepository.save(view);
    }

    private void publishReservationFailed(String orderId, String reason) {
        ProductEvents.StockReservationFailed failed = new ProductEvents.StockReservationFailed(orderId, reason);
        publishSagaEvent(orderId, ProductEvents.STOCK_RESERVATION_FAILED, failed);
        stockReservationFailedCounter.increment();
        log.warn("Stock reservation failed for order {}: {}", orderId, reason);
    }

    private PendingKafkaEvent appendEvent(String aggregateId, String eventType, long version, Object payloadObj) {
        try {
            String payloadJson = objectMapper.writeValueAsString(payloadObj);
            EventEnvelope envelope = EventEnvelope.of(aggregateId, "Product", eventType, version, payloadJson);
            ProductEventEntity entity = new ProductEventEntity(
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
            throw new IllegalStateException("Failed to append product event", e);
        }
    }

    private void publishAll(List<PendingKafkaEvent> pending) {
        for (PendingKafkaEvent msg : pending) {
            kafkaTemplate.send(KafkaTopics.PRODUCT_EVENTS, msg.key(), msg.payload());
        }
    }

    private void publishSagaEvent(String orderId, String eventType, Object payloadObj) {
        try {
            String payloadJson = objectMapper.writeValueAsString(payloadObj);
            EventEnvelope envelope = EventEnvelope.of(orderId, "InventorySaga", eventType, 1L, payloadJson);
            kafkaTemplate.send(KafkaTopics.PRODUCT_EVENTS, orderId, objectMapper.writeValueAsString(envelope));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to publish inventory saga event", e);
        }
    }

    private void evictCache(String productId) {
        try {
            redisTemplate.delete(List.of(CACHE_ALL_PRODUCTS, CACHE_PRODUCT_PREFIX + productId));
        } catch (Exception e) {
            log.warn("Redis cache eviction failed: {}", e.getMessage());
        }
    }
}
