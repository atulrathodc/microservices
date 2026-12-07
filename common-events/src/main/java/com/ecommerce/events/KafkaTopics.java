package com.ecommerce.events;

public final class KafkaTopics {
    private KafkaTopics() {}

    public static final String PRODUCT_EVENTS = "ecommerce.product.events";
    public static final String ORDER_EVENTS = "ecommerce.order.events";
    public static final String PAYMENT_EVENTS = "ecommerce.payment.events";
}
