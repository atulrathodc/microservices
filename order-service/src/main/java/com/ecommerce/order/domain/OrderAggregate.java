package com.ecommerce.order.domain;

import com.ecommerce.events.OrderEvents;
import com.ecommerce.events.OrderItemDto;
import com.ecommerce.order.eventstore.OrderEventEntity;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class OrderAggregate {

    public enum Status {
        PENDING,
        STOCK_RESERVED,
        CONFIRMED,
        SHIPPED,
        CANCELLED
    }

    private String orderId;
    private String customerName;
    private String customerEmail;
    private String shippingAddress;
    private String paymentMethod;
    private List<OrderItemDto> items = new ArrayList<>();
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private Status status = Status.PENDING;
    private String paymentId;
    private String transactionRef;
    private String trackingNumber;
    private String cancellationReason;
    private boolean stockReserved = false;
    private long version = 0;

    public static OrderAggregate rehydrate(List<OrderEventEntity> events, ObjectMapper mapper) {
        OrderAggregate agg = new OrderAggregate();
        for (OrderEventEntity event : events) {
            agg.apply(event, mapper);
        }
        return agg;
    }

    public void apply(OrderEventEntity event, ObjectMapper mapper) {
        try {
            switch (event.getEventType()) {
                case OrderEvents.ORDER_CREATED -> {
                    OrderEvents.OrderCreated e = mapper.readValue(event.getPayload(), OrderEvents.OrderCreated.class);
                    this.orderId = e.orderId();
                    this.customerName = e.customerName();
                    this.customerEmail = e.customerEmail();
                    this.shippingAddress = e.shippingAddress();
                    this.paymentMethod = e.paymentMethod();
                    this.items = e.items();
                    this.totalAmount = e.totalAmount();
                    this.status = Status.PENDING;
                }
                case OrderEvents.ORDER_STOCK_RESERVED -> {
                    this.stockReserved = true;
                    this.status = Status.STOCK_RESERVED;
                }
                case OrderEvents.ORDER_PAYMENT_SUCCEEDED -> {
                    OrderEvents.OrderPaymentSucceeded e = mapper.readValue(event.getPayload(), OrderEvents.OrderPaymentSucceeded.class);
                    this.paymentId = e.paymentId();
                    this.transactionRef = e.transactionRef();
                }
                case OrderEvents.ORDER_PAYMENT_FAILED -> {
                    OrderEvents.OrderPaymentFailed e = mapper.readValue(event.getPayload(), OrderEvents.OrderPaymentFailed.class);
                    this.cancellationReason = e.reason();
                }
                case OrderEvents.ORDER_CONFIRMED -> this.status = Status.CONFIRMED;
                case OrderEvents.ORDER_SHIPPED -> {
                    OrderEvents.OrderShipped e = mapper.readValue(event.getPayload(), OrderEvents.OrderShipped.class);
                    this.trackingNumber = e.trackingNumber();
                    this.status = Status.SHIPPED;
                }
                case OrderEvents.ORDER_CANCELLED -> {
                    OrderEvents.OrderCancelled e = mapper.readValue(event.getPayload(), OrderEvents.OrderCancelled.class);
                    this.cancellationReason = e.reason();
                    this.status = Status.CANCELLED;
                }
                default -> {
                    // ignore unknown
                }
            }
            this.version = event.getVersion();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to replay order event " + event.getEventId(), ex);
        }
    }

    public String getOrderId() { return orderId; }
    public String getCustomerName() { return customerName; }
    public String getCustomerEmail() { return customerEmail; }
    public String getShippingAddress() { return shippingAddress; }
    public String getPaymentMethod() { return paymentMethod; }
    public List<OrderItemDto> getItems() { return items; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public Status getStatus() { return status; }
    public String getPaymentId() { return paymentId; }
    public String getTransactionRef() { return transactionRef; }
    public String getTrackingNumber() { return trackingNumber; }
    public String getCancellationReason() { return cancellationReason; }
    public boolean isStockReserved() { return stockReserved; }
    public long getVersion() { return version; }
}
