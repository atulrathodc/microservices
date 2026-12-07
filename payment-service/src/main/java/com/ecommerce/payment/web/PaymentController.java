package com.ecommerce.payment.web;

import com.ecommerce.payment.eventstore.PaymentEventEntity;
import com.ecommerce.payment.readmodel.PaymentViewEntity;
import com.ecommerce.payment.service.PaymentEventService;
import com.ecommerce.payment.service.StripeGatewayClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
@CrossOrigin(origins = "*")
public class PaymentController {

    private final PaymentEventService paymentEventService;
    private final StripeGatewayClient stripeGatewayClient;

    public PaymentController(PaymentEventService paymentEventService, StripeGatewayClient stripeGatewayClient) {
        this.paymentEventService = paymentEventService;
        this.stripeGatewayClient = stripeGatewayClient;
    }

    @GetMapping
    public List<PaymentViewEntity> listPayments() {
        return paymentEventService.getAllPayments();
    }

    @GetMapping("/order/{orderId}")
    public ResponseEntity<PaymentViewEntity> getByOrderId(@PathVariable String orderId) {
        return paymentEventService.getByOrderId(orderId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/events")
    public List<PaymentEventEntity> getPaymentEvents(@PathVariable String id) {
        return paymentEventService.getEventsForPayment(id);
    }

    @GetMapping("/stripe/config")
    public Map<String, Object> getStripeConfig() {
        return Map.of(
                "mode", stripeGatewayClient.getMode(),
                "currency", stripeGatewayClient.getCurrency(),
                "liveApiEnabled", stripeGatewayClient.isLiveApiEnabled()
        );
    }
}
