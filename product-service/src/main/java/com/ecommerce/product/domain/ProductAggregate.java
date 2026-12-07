package com.ecommerce.product.domain;

import com.ecommerce.events.ProductEvents;
import com.ecommerce.product.eventstore.ProductEventEntity;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;

public class ProductAggregate {

    private String productId;
    private String name;
    private String description;
    private String category;
    private BigDecimal price;
    private int stock;
    private String imageUrl;
    private long version = 0;

    public static ProductAggregate rehydrate(List<ProductEventEntity> events, ObjectMapper mapper) {
        ProductAggregate aggregate = new ProductAggregate();
        for (ProductEventEntity event : events) {
            aggregate.apply(event, mapper);
        }
        return aggregate;
    }

    public void apply(ProductEventEntity event, ObjectMapper mapper) {
        try {
            switch (event.getEventType()) {
                case ProductEvents.PRODUCT_CREATED -> {
                    ProductEvents.ProductCreated e = mapper.readValue(event.getPayload(), ProductEvents.ProductCreated.class);
                    this.productId = e.productId();
                    this.name = e.name();
                    this.description = e.description();
                    this.category = e.category();
                    this.price = e.price();
                    this.stock = e.initialStock();
                    this.imageUrl = e.imageUrl();
                }
                case ProductEvents.STOCK_ADJUSTED -> {
                    ProductEvents.StockAdjusted e = mapper.readValue(event.getPayload(), ProductEvents.StockAdjusted.class);
                    this.stock += e.delta();
                }
                default -> {
                    // Other event types do not mutate product state
                }
            }
            this.version = event.getVersion();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to replay product event " + event.getEventId(), ex);
        }
    }

    public String getProductId() { return productId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getCategory() { return category; }
    public BigDecimal getPrice() { return price; }
    public int getStock() { return stock; }
    public String getImageUrl() { return imageUrl; }
    public long getVersion() { return version; }
}
