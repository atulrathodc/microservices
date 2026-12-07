package com.ecommerce.order.service;

import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderEvents;
import com.ecommerce.events.OrderItemDto;
import com.ecommerce.order.domain.OrderAggregate;
import com.ecommerce.order.eventstore.OrderEventRepository;
import com.ecommerce.order.readmodel.OrderViewEntity;
import com.ecommerce.order.readmodel.OrderViewRepository;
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
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DataJpaTest
class OrderEventServiceTest {

    @Autowired
    private OrderEventRepository eventRepository;

    @Autowired
    private OrderViewRepository viewRepository;

    private KafkaTemplate<String, String> kafkaTemplate;
    private StringRedisTemplate redisTemplate;
    private RedisCartService cartService;
    private SimpleMeterRegistry meterRegistry;
    private OrderEventService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        cartService = mock(RedisCartService.class);

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        meterRegistry = new SimpleMeterRegistry();
        service = new OrderEventService(eventRepository, viewRepository, kafkaTemplate, redisTemplate, cartService, mapper, meterRegistry);
    }

    @Test
    void fullOrderLifecycleHappyPathAndReplay() {
        List<OrderItemDto> items = List.of(
                new OrderItemDto("PROD-1", "Keyboard", 2, new BigDecimal("150.00"))
        );

        OrderViewEntity created = service.createOrder("Atul", "atul@example.com", "Bhopal", "VISA_4242", items, "sess-1");
        assertThat(created.getStatus()).isEqualTo("PENDING");
        assertThat(created.getTotalAmount()).isEqualByComparingTo("300.00");
        verify(cartService).clearCart("sess-1");

        service.handleStockReserved(created.getOrderId());
        assertThat(viewRepository.findById(created.getOrderId()).orElseThrow().getStatus()).isEqualTo("STOCK_RESERVED");

        service.handlePaymentProcessed(created.getOrderId(), "PAY-1", "TXN-ABC");
        OrderViewEntity confirmed = viewRepository.findById(created.getOrderId()).orElseThrow();
        assertThat(confirmed.getStatus()).isEqualTo("CONFIRMED");
        assertThat(confirmed.getTransactionRef()).isEqualTo("TXN-ABC");

        OrderViewEntity shipped = service.shipOrder(created.getOrderId());
        assertThat(shipped.getStatus()).isEqualTo("SHIPPED");
        assertThat(shipped.getTrackingNumber()).startsWith("TRK-");

        // Replay directly from H2 Event Store
        OrderAggregate replayed = service.loadAggregate(created.getOrderId());
        assertThat(replayed.getStatus()).isEqualTo(OrderAggregate.Status.SHIPPED);
        assertThat(replayed.getVersion()).isEqualTo(5L);
        assertThat(eventRepository.findByAggregateIdOrderByVersionAsc(created.getOrderId())).hasSize(5);

        // Cannot cancel a shipped order
        assertThatThrownBy(() -> service.cancelOrder(created.getOrderId(), "Changed mind"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void paymentFailureTriggersCompensatingCancelWithReleaseStock() {
        List<OrderItemDto> items = List.of(
                new OrderItemDto("PROD-2", "Headphones", 1, new BigDecimal("299.00"))
        );

        OrderViewEntity created = service.createOrder("Atul", "atul@example.com", "Bhopal", "FAIL_CARD", items, null);
        service.handleStockReserved(created.getOrderId());
        service.handlePaymentFailed(created.getOrderId(), "Card declined");

        OrderViewEntity cancelled = viewRepository.findById(created.getOrderId()).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo("CANCELLED");
        assertThat(cancelled.getCancellationReason()).contains("Card declined");
        verify(kafkaTemplate).send(eq(KafkaTopics.ORDER_EVENTS), eq(created.getOrderId()), contains("\\\"releaseStock\\\":true"));
        assertThat(meterRegistry.counter("ecommerce_orders_cancelled_total").count()).isEqualTo(1.0);
    }
}
