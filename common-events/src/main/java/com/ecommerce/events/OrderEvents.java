package com.ecommerce.events;

import java.math.BigDecimal;
import java.util.List;

public final class OrderEvents {
    private OrderEvents() {}

    public static final String ORDER_CREATED = "OrderCreated";
    public static final String ORDER_STOCK_RESERVED = "OrderStockReserved";
    public static final String ORDER_PAYMENT_SUCCEEDED = "OrderPaymentSucceeded";
    public static final String ORDER_PAYMENT_FAILED = "OrderPaymentFailed";
    public static final String ORDER_CONFIRMED = "OrderConfirmed";
    public static final String ORDER_SHIPPED = "OrderShipped";
    public static final String ORDER_CANCELLED = "OrderCancelled";

    public record OrderCreated(
            String orderId,
            String customerName,
            String customerEmail,
            String shippingAddress,
            String paymentMethod,
            List<OrderItemDto> items,
            BigDecimal totalAmount
    ) {}

    public record OrderStockReserved(
            String orderId,
            BigDecimal totalAmount,
            String paymentMethod,
            String customerEmail
    ) {}

    public record OrderPaymentSucceeded(
            String orderId,
            String paymentId,
            String transactionRef
    ) {}

    public record OrderPaymentFailed(
            String orderId,
            String reason
    ) {}

    public record OrderConfirmed(
            String orderId
    ) {}

    public record OrderShipped(
            String orderId,
            String trackingNumber
    ) {}

    public record OrderCancelled(
            String orderId,
            String reason,
            boolean releaseStock,
            List<OrderItemDto> items
    ) {}
}
