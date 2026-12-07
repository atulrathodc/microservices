package com.ecommerce.payment.service;

import com.stripe.Stripe;
import com.stripe.exception.CardException;
import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.param.PaymentIntentCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@Component
public class StripeGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(StripeGatewayClient.class);

    private final String secretKey;
    private final String currency;

    public record ChargeResult(
            boolean succeeded,
            String paymentIntentId,
            String failureReason,
            String mode
    ) {}

    public StripeGatewayClient(
            @Value("${stripe.secret-key:}") String secretKey,
            @Value("${stripe.currency:usd}") String currency
    ) {
        this.secretKey = secretKey == null ? "" : secretKey.trim();
        this.currency = currency == null || currency.isBlank() ? "usd" : currency.toLowerCase();
        if (isLiveApiEnabled()) {
            Stripe.apiKey = this.secretKey;
            log.info("Stripe Payment Gateway initialized in STRIPE_API mode (currency={})", this.currency);
        } else {
            log.info("STRIPE_SECRET_KEY not set — running Stripe Payment Gateway in STRIPE_SANDBOX_SIMULATOR mode");
        }
    }

    public boolean isLiveApiEnabled() {
        return secretKey.startsWith("sk_test_") || secretKey.startsWith("sk_live_");
    }

    public String getCurrency() {
        return currency;
    }

    public String getMode() {
        return isLiveApiEnabled() ? "STRIPE_API" : "STRIPE_SANDBOX_SIMULATOR";
    }

    public ChargeResult charge(String orderId, BigDecimal amount, String paymentMethod) {
        String stripePm = resolveStripePaymentMethod(paymentMethod);
        long amountInCents = amount.multiply(BigDecimal.valueOf(100)).longValue();

        if (isLiveApiEnabled()) {
            return chargeViaStripeApi(orderId, amountInCents, stripePm);
        }
        return simulateStripeCharge(orderId, amountInCents, stripePm);
    }

    private ChargeResult chargeViaStripeApi(String orderId, long amountInCents, String stripePm) {
        try {
            PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
                    .setAmount(amountInCents)
                    .setCurrency(currency)
                    .setPaymentMethod(stripePm)
                    .setConfirm(true)
                    .setDescription("EventShop Order " + orderId)
                    .putMetadata("orderId", orderId)
                    .setAutomaticPaymentMethods(
                            PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
                                    .setEnabled(true)
                                    .setAllowRedirects(PaymentIntentCreateParams.AutomaticPaymentMethods.AllowRedirects.NEVER)
                                    .build()
                    )
                    .build();

            PaymentIntent intent = PaymentIntent.create(params);
            if ("succeeded".equalsIgnoreCase(intent.getStatus())) {
                return new ChargeResult(true, intent.getId(), null, "STRIPE_API");
            }
            return new ChargeResult(false, intent.getId(), "Stripe PaymentIntent status: " + intent.getStatus(), "STRIPE_API");
        } catch (CardException e) {
            String msg = e.getStripeError() != null && e.getStripeError().getMessage() != null
                    ? e.getStripeError().getMessage()
                    : e.getMessage();
            log.warn("Stripe card declined for order {}: {}", orderId, msg);
            return new ChargeResult(false, null, msg, "STRIPE_API");
        } catch (StripeException e) {
            log.error("Stripe API error for order {}: {}", orderId, e.getMessage());
            return new ChargeResult(false, null, "Stripe error: " + e.getMessage(), "STRIPE_API");
        }
    }

    private ChargeResult simulateStripeCharge(String orderId, long amountInCents, String stripePm) {
        if (amountInCents > 5_000_000L) {
            return new ChargeResult(false, null, "Amount exceeds Stripe single transaction limit ($50,000)", "STRIPE_SANDBOX_SIMULATOR");
        }
        Map<String, String> declineReasons = Map.of(
                "pm_card_chargeDeclined", "Your card was declined (generic_decline).",
                "pm_card_chargeDeclinedInsufficientFunds", "Your card has insufficient funds (insufficient_funds).",
                "pm_card_chargeDeclinedExpiredCard", "Your card has expired (expired_card).",
                "pm_card_chargeDeclinedIncorrectCvc", "Your card's security code is incorrect (incorrect_cvc).",
                "pm_card_chargeDeclinedFraudulent", "Your card was declined as fraudulent (fraudulent)."
        );
        if (declineReasons.containsKey(stripePm)) {
            return new ChargeResult(false, null, declineReasons.get(stripePm), "STRIPE_SANDBOX_SIMULATOR");
        }
        String simulatedPi = "pi_sim_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return new ChargeResult(true, simulatedPi, null, "STRIPE_SANDBOX_SIMULATOR");
    }

    private String resolveStripePaymentMethod(String paymentMethod) {
        if (paymentMethod == null || paymentMethod.isBlank()) {
            return "pm_card_visa";
        }
        return switch (paymentMethod) {
            case "VISA_4242", "UPI_INSTANT" -> "pm_card_visa";
            case "FAIL_CARD" -> "pm_card_chargeDeclined";
            default -> paymentMethod;
        };
    }
}
