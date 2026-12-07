package com.ecommerce.product.kafka;

import com.ecommerce.events.EventEnvelope;
import com.ecommerce.events.KafkaTopics;
import com.ecommerce.events.OrderEvents;
import com.ecommerce.product.service.ProductEventService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderEventsConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventsConsumer.class);

    private final ProductEventService productEventService;
    private final ObjectMapper objectMapper;

    public OrderEventsConsumer(ProductEventService productEventService, ObjectMapper objectMapper) {
        this.productEventService = productEventService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = KafkaTopics.ORDER_EVENTS, groupId = "product-service-group")
    public void onOrderEvent(String message) {
        try {
            EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
            switch (envelope.eventType()) {
                case OrderEvents.ORDER_CREATED -> {
                    OrderEvents.OrderCreated event = objectMapper.readValue(envelope.payload(), OrderEvents.OrderCreated.class);
                    log.info("Received OrderCreated for order {}", event.orderId());
                    productEventService.reserveStockForOrder(event.orderId(), event.items());
                }
                case OrderEvents.ORDER_CANCELLED -> {
                    OrderEvents.OrderCancelled event = objectMapper.readValue(envelope.payload(), OrderEvents.OrderCancelled.class);
                    if (event.releaseStock()) {
                        log.info("Received OrderCancelled (releaseStock=true) for order {}", event.orderId());
                        productEventService.releaseStockForOrder(event.orderId(), event.items(), event.reason());
                    }
                }
                default -> {
                    // Ignore other order lifecycle events
                }
            }
        } catch (Exception e) {
            log.error("Error processing order event in product-service: {}", e.getMessage(), e);
        }
    }
}
