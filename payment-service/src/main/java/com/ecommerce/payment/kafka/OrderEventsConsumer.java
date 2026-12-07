package com.ecommerce.payment.kafka;

import com.ecommerce.events.EventEnvelope;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderEvents;
import com.ecommerce.payment.service.PaymentEventService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderEventsConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventsConsumer.class);

    private final PaymentEventService paymentEventService;
    private final ObjectMapper objectMapper;

    public OrderEventsConsumer(PaymentEventService paymentEventService, ObjectMapper objectMapper) {
        this.paymentEventService = paymentEventService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = KafkaTopics.ORDER_EVENTS, groupId = "payment-service-group")
    public void onOrderEvent(String message) {
        try {
            EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
            if (OrderEvents.ORDER_STOCK_RESERVED.equals(envelope.eventType())) {
                OrderEvents.OrderStockReserved event = objectMapper.readValue(envelope.payload(), OrderEvents.OrderStockReserved.class);
                log.info("Received OrderStockReserved for order {}, processing payment...", event.orderId());
                paymentEventService.processPaymentForOrder(event.orderId(), event.totalAmount(), event.paymentMethod());
            }
        } catch (Exception e) {
            log.error("Error processing order event in payment-service: {}", e.getMessage(), e);
        }
    }
}
