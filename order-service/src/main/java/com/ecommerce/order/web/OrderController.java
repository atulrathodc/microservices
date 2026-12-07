package com.ecommerce.order.web;

import com.ecommerce.events.OrderItemDto;
import com.ecommerce.order.domain.OrderAggregate;
import com.ecommerce.order.eventstore.OrderEventEntity;
import com.ecommerce.order.readmodel.OrderViewEntity;
import com.ecommerce.order.service.OrderEventService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
@CrossOrigin(origins = "*")
public class OrderController {

    private final OrderEventService orderEventService;

    public OrderController(OrderEventService orderEventService) {
        this.orderEventService = orderEventService;
    }

    public record CreateOrderRequest(
            @NotBlank String customerName,
            @NotBlank @Email String customerEmail,
            @NotBlank String shippingAddress,
            @NotBlank String paymentMethod,
            @NotEmpty List<OrderItemDto> items,
            String sessionId
    ) {}

    public record CancelOrderRequest(String reason) {}

    @GetMapping
    public List<OrderViewEntity> listOrders() {
        return orderEventService.getAllOrders();
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderViewEntity> getOrder(@PathVariable String id) {
        return orderEventService.getOrderById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<OrderViewEntity> createOrder(@Valid @RequestBody CreateOrderRequest req) {
        OrderViewEntity created = orderEventService.createOrder(
                req.customerName(),
                req.customerEmail(),
                req.shippingAddress(),
                req.paymentMethod(),
                req.items(),
                req.sessionId()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/{id}/ship")
    public ResponseEntity<?> shipOrder(@PathVariable String id) {
        try {
            return ResponseEntity.ok(orderEventService.shipOrder(id));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<?> cancelOrder(@PathVariable String id, @RequestBody(required = false) CancelOrderRequest req) {
        try {
            String reason = (req != null && req.reason() != null && !req.reason().isBlank())
                    ? req.reason() : "Cancelled by customer";
            return ResponseEntity.ok(orderEventService.cancelOrder(id, reason));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/{id}/events")
    public List<OrderEventEntity> getOrderEvents(@PathVariable String id) {
        return orderEventService.getEventsForOrder(id);
    }

    @GetMapping("/events/recent")
    public List<OrderEventEntity> getRecentOrderEvents() {
        return orderEventService.getRecentEvents();
    }

    @PostMapping("/{id}/replay")
    public ResponseEntity<?> replayOrder(@PathVariable String id) {
        try {
            OrderAggregate replayed = orderEventService.loadAggregate(id);
            List<OrderEventEntity> events = orderEventService.getEventsForOrder(id);
            return ResponseEntity.ok(Map.of(
                    "orderId", replayed.getOrderId(),
                    "status", replayed.getStatus().name(),
                    "version", replayed.getVersion(),
                    "eventsReplayed", events.size(),
                    "totalAmount", replayed.getTotalAmount(),
                    "stockReserved", replayed.isStockReserved(),
                    "trackingNumber", replayed.getTrackingNumber() == null ? "" : replayed.getTrackingNumber(),
                    "transactionRef", replayed.getTransactionRef() == null ? "" : replayed.getTransactionRef()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
