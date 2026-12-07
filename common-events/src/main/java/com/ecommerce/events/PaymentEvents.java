package com.ecommerce.events;

import java.math.BigDecimal;

public final class PaymentEvents {
    private PaymentEvents() {}

    public static final String PAYMENT_PROCESSED = "PaymentProcessed";
    public static final String PAYMENT_FAILED = "PaymentFailed";

    public record PaymentProcessed(
            String paymentId,
            String orderId,
            BigDecimal amount,
            String paymentMethod,
            String transactionRef
    ) {}

    public record PaymentFailed(
            String paymentId,
            String orderId,
            BigDecimal amount,
            String paymentMethod,
            String reason
    ) {}
}
