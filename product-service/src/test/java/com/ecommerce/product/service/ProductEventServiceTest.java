package com.ecommerce.product.service;

import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderItemDto;
import com.ecommerce.events.ProductEvents;
import com.ecommerce.product.eventstore.ProductEventEntity;
import com.ecommerce.product.eventstore.ProductEventRepository;
import com.ecommerce.product.readmodel.ProductViewEntity;
import com.ecommerce.product.readmodel.ProductViewRepository;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DataJpaTest
class ProductEventServiceTest {

    @Autowired
    private ProductEventRepository eventRepository;

    @Autowired
    private ProductViewRepository viewRepository;

    private KafkaTemplate<String, String> kafkaTemplate;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private SimpleMeterRegistry meterRegistry;
    private ProductEventService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        meterRegistry = new SimpleMeterRegistry();
        service = new ProductEventService(eventRepository, viewRepository, kafkaTemplate, redisTemplate, mapper, meterRegistry);
    }

    @Test
    void createProductAppendsEventUpdatesProjectionAndPublishesToKafka() {
        ProductViewEntity created = service.createProduct(
                "4K Monitor", "IPS Display", "Electronics", new BigDecimal("449.50"), 10, ""
        );

        assertThat(created.getProductId()).startsWith("PROD-");
        assertThat(created.getStock()).isEqualTo(10);

        List<ProductEventEntity> events = eventRepository.findByAggregateIdOrderByVersionAsc(created.getProductId());
        assertThat(events).hasSize(1);
        assertThat(events.get(0).getEventType()).isEqualTo(ProductEvents.PRODUCT_CREATED);
        assertThat(meterRegistry.counter("ecommerce_events_appended_total", "service", "product-service").count()).isEqualTo(1.0);
        verify(kafkaTemplate).send(eq(KafkaTopics.PRODUCT_EVENTS), eq(created.getProductId()), contains(ProductEvents.PRODUCT_CREATED));
    }

    @Test
    void reserveAndReleaseStockFollowsSagaFlow() {
        ProductViewEntity p = service.createProduct("SSD 2TB", "NVMe", "Electronics", new BigDecimal("199.99"), 5, "");
        OrderItemDto item = new OrderItemDto(p.getProductId(), p.getName(), 3, p.getPrice());

        service.reserveStockForOrder("ORD-100", List.of(item));

        ProductViewEntity afterReserve = viewRepository.findById(p.getProductId()).orElseThrow();
        assertThat(afterReserve.getStock()).isEqualTo(2);
        assertThat(afterReserve.getVersion()).isEqualTo(2L);
        verify(kafkaTemplate).send(eq(KafkaTopics.PRODUCT_EVENTS), eq("ORD-100"), contains(ProductEvents.STOCK_RESERVED));

        // Attempting to reserve 4 more should fail without altering stock
        OrderItemDto tooMany = new OrderItemDto(p.getProductId(), p.getName(), 4, p.getPrice());
        service.reserveStockForOrder("ORD-101", List.of(tooMany));
        assertThat(viewRepository.findById(p.getProductId()).orElseThrow().getStock()).isEqualTo(2);
        verify(kafkaTemplate).send(eq(KafkaTopics.PRODUCT_EVENTS), eq("ORD-101"), contains(ProductEvents.STOCK_RESERVATION_FAILED));

        // Release stock for cancelled order
        service.releaseStockForOrder("ORD-100", List.of(item), "Payment failed");
        assertThat(viewRepository.findById(p.getProductId()).orElseThrow().getStock()).isEqualTo(5);
        verify(kafkaTemplate).send(eq(KafkaTopics.PRODUCT_EVENTS), eq("ORD-100"), contains(ProductEvents.STOCK_RELEASED));
    }

    @Test
    void adjustStockRejectsNegativeResult() {
        ProductViewEntity p = service.createProduct("Desk Lamp", "LED", "Home", new BigDecimal("69.99"), 2, "");
        assertThatThrownBy(() -> service.adjustStock(p.getProductId(), -5, "Invalid deduction"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Insufficient stock");
    }

    @Test
    void getAllProductsUsesRedisCacheOnHit() throws Exception {
        ProductViewEntity p = service.createProduct("Coffee Kit", "Pour over", "Home", new BigDecimal("84.00"), 12, "");
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        when(valueOps.get("products:all")).thenReturn(mapper.writeValueAsString(List.of(p)));

        List<ProductViewEntity> cached = service.getAllProducts();

        assertThat(cached).hasSize(1);
        assertThat(cached.get(0).getName()).isEqualTo("Coffee Kit");
        assertThat(meterRegistry.counter("ecommerce_redis_cache_hits_total", "service", "product-service").count()).isEqualTo(1.0);
    }
}
