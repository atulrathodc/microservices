package com.ecommerce.events;

import java.math.BigDecimal;
import java.util.List;

public final class ProductEvents {
    private ProductEvents() {}

    public static final String PRODUCT_CREATED = "ProductCreated";
    public static final String STOCK_ADJUSTED = "StockAdjusted";
    public static final String STOCK_RESERVED = "StockReserved";
    public static final String STOCK_RESERVATION_FAILED = "StockReservationFailed";
    public static final String STOCK_RELEASED = "StockReleased";

    public record ProductCreated(
            String productId,
            String name,
            String description,
            String category,
            BigDecimal price,
            int initialStock,
            String imageUrl
    ) {}

    public record StockAdjusted(
            String productId,
            int delta,
            String reason
    ) {}

    public record StockReserved(
            String orderId,
            List<OrderItemDto> items
    ) {}

    public record StockReservationFailed(
            String orderId,
            String reason
    ) {}

    public record StockReleased(
            String orderId,
            List<OrderItemDto> items,
            String reason
    ) {}
}
