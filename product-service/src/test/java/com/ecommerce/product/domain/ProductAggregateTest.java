package com.ecommerce.product.domain;

import com.ecommerce.events.ProductEvents;
import com.ecommerce.product.eventstore.ProductEventEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProductAggregateTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void rehydrateReplaysProductCreatedAndStockAdjustments() throws Exception {
        String productId = "PROD-TEST01";
        ProductEventEntity e1 = new ProductEventEntity(
                "evt-1",
                productId,
                ProductEvents.PRODUCT_CREATED,
                1L,
                Instant.now(),
                mapper.writeValueAsString(new ProductEvents.ProductCreated(
                        productId, "Mechanical Keyboard", "Tactile 75%", "Electronics",
                        new BigDecimal("149.99"), 20, ""
                ))
        );
        ProductEventEntity e2 = new ProductEventEntity(
                "evt-2",
                productId,
                ProductEvents.STOCK_ADJUSTED,
                2L,
                Instant.now(),
                mapper.writeValueAsString(new ProductEvents.StockAdjusted(productId, -3, "Reserved for ORD-1"))
        );
        ProductEventEntity e3 = new ProductEventEntity(
                "evt-3",
                productId,
                ProductEvents.STOCK_ADJUSTED,
                3L,
                Instant.now(),
                mapper.writeValueAsString(new ProductEvents.StockAdjusted(productId, 5, "Restock"))
        );

        ProductAggregate aggregate = ProductAggregate.rehydrate(List.of(e1, e2, e3), mapper);

        assertThat(aggregate.getProductId()).isEqualTo(productId);
        assertThat(aggregate.getName()).isEqualTo("Mechanical Keyboard");
        assertThat(aggregate.getPrice()).isEqualByComparingTo("149.99");
        assertThat(aggregate.getStock()).isEqualTo(22);
        assertThat(aggregate.getVersion()).isEqualTo(3L);
    }
}
