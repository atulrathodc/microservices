package com.ecommerce.order.kafka;

import com.ecommerce.events.EventEnvelope;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.PaymentEvents;
import com.ecommerce.events.ProductEvents;
import com.ecommerce.order.service.OrderEventService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderSagaConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaConsumer.class);

    private final OrderEventService orderEventService;
    private final ObjectMapper objectMapper;

    public OrderSagaConsumer(OrderEventService orderEventService, ObjectMapper objectMapper) {
        this.orderEventService = orderEventService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = KafkaTopics.PRODUCT_EVENTS, groupId = "order-service-group")
    public void onProductEvent(String message) {
        try {
            EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
            switch (envelope.eventType()) {
                case ProductEvents.STOCK_RESERVED -> {
                    ProductEvents.StockReserved event = objectMapper.readValue(envelope.payload(), ProductEvents.StockReserved.class);
                    log.info("Saga: StockReserved received for order {}", event.orderId());
                    orderEventService.handleStockReserved(event.orderId());
                }
                case ProductEvents.STOCK_RESERVATION_FAILED -> {
                    ProductEvents.StockReservationFailed event = objectMapper.readValue(envelope.payload(), ProductEvents.StockReservationFailed.class);
                    log.warn("Saga: StockReservationFailed for order {}: {}", event.orderId(), event.reason());
                    orderEventService.handleStockReservationFailed(event.orderId(), event.reason());
                }
                default -> {
                    // Ignore catalog mutations
                }
            }
        } catch (Exception e) {
            log.error("Error handling product event in order-service: {}", e.getMessage(), e);
        }
    }

    @KafkaListener(topics = KafkaTopics.PAYMENT_EVENTS, groupId = "order-service-group")
    public void onPaymentEvent(String message) {
        try {
            EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
            switch (envelope.eventType()) {
                case PaymentEvents.PAYMENT_PROCESSED -> {
                    PaymentEvents.PaymentProcessed event = objectMapper.readValue(envelope.payload(), PaymentEvents.PaymentProcessed.class);
                    log.info("Saga: PaymentProcessed received for order {}", event.orderId());
                    orderEventService.handlePaymentProcessed(event.orderId(), event.paymentId(), event.transactionRef());
                }
                case PaymentEvents.PAYMENT_FAILED -> {
                    PaymentEvents.PaymentFailed event = objectMapper.readValue(envelope.payload(), PaymentEvents.PaymentFailed.class);
                    log.warn("Saga: PaymentFailed received for order {}: {}", event.orderId(), event.reason());
                    orderEventService.handlePaymentFailed(event.orderId(), event.reason());
                }
                default -> {
                    // Ignore
                }
            }
        } catch (Exception e) {
            log.error("Error handling payment event in order-service: {}", e.getMessage(), e);
        }
    }
}
