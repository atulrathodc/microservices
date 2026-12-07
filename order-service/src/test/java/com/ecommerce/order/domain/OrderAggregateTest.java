package com.ecommerce.order.domain;

import com.ecommerce.events.OrderEvents;
import com.ecommerce.events.OrderItemDto;
import com.ecommerce.order.eventstore.OrderEventEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrderAggregateTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void rehydrateHappyPathReachesShippedState() throws Exception {
        String orderId = "ORD-HAPPY1";
        List<OrderItemDto> items = List.of(new OrderItemDto("PROD-1", "Keyboard", 2, new BigDecimal("100.00")));

        List<OrderEventEntity> stream = List.of(
                new OrderEventEntity("e1", orderId, OrderEvents.ORDER_CREATED, 1L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderCreated(
                                orderId, "Atul", "atul@example.com", "Bhopal", "VISA_4242", items, new BigDecimal("200.00")))),
                new OrderEventEntity("e2", orderId, OrderEvents.ORDER_STOCK_RESERVED, 2L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderStockReserved(
                                orderId, new BigDecimal("200.00"), "VISA_4242", "atul@example.com"))),
                new OrderEventEntity("e3", orderId, OrderEvents.ORDER_PAYMENT_SUCCEEDED, 3L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderPaymentSucceeded(orderId, "PAY-1", "TXN-999"))),
                new OrderEventEntity("e4", orderId, OrderEvents.ORDER_CONFIRMED, 4L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderConfirmed(orderId))),
                new OrderEventEntity("e5", orderId, OrderEvents.ORDER_SHIPPED, 5L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderShipped(orderId, "TRK-12345")))
        );

        OrderAggregate agg = OrderAggregate.rehydrate(stream, mapper);

        assertThat(agg.getStatus()).isEqualTo(OrderAggregate.Status.SHIPPED);
        assertThat(agg.isStockReserved()).isTrue();
        assertThat(agg.getTransactionRef()).isEqualTo("TXN-999");
        assertThat(agg.getTrackingNumber()).isEqualTo("TRK-12345");
        assertThat(agg.getVersion()).isEqualTo(5L);
    }

    @Test
    void rehydratePaymentFailurePathReachesCancelledState() throws Exception {
        String orderId = "ORD-FAIL1";
        List<OrderItemDto> items = List.of(new OrderItemDto("PROD-1", "Keyboard", 1, new BigDecimal("100.00")));

        List<OrderEventEntity> stream = List.of(
                new OrderEventEntity("e1", orderId, OrderEvents.ORDER_CREATED, 1L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderCreated(
                                orderId, "Atul", "atul@example.com", "Bhopal", "FAIL_CARD", items, new BigDecimal("100.00")))),
                new OrderEventEntity("e2", orderId, OrderEvents.ORDER_STOCK_RESERVED, 2L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderStockReserved(
                                orderId, new BigDecimal("100.00"), "FAIL_CARD", "atul@example.com"))),
                new OrderEventEntity("e3", orderId, OrderEvents.ORDER_PAYMENT_FAILED, 3L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderPaymentFailed(orderId, "Card declined"))),
                new OrderEventEntity("e4", orderId, OrderEvents.ORDER_CANCELLED, 4L, Instant.now(),
                        mapper.writeValueAsString(new OrderEvents.OrderCancelled(orderId, "Payment failed: Card declined", true, items)))
        );

        OrderAggregate agg = OrderAggregate.rehydrate(stream, mapper);

        assertThat(agg.getStatus()).isEqualTo(OrderAggregate.Status.CANCELLED);
        assertThat(agg.getCancellationReason()).contains("Card declined");
        assertThat(agg.getVersion()).isEqualTo(4L);
    }
}
