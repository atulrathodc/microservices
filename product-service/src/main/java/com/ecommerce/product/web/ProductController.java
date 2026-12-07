package com.ecommerce.product.web;

import com.ecommerce.product.eventstore.ProductEventEntity;
import com.ecommerce.product.readmodel.ProductViewEntity;
import com.ecommerce.product.service.ProductEventService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@CrossOrigin(origins = "*")
public class ProductController {

    private final ProductEventService productEventService;

    public ProductController(ProductEventService productEventService) {
        this.productEventService = productEventService;
    }

    public record CreateProductRequest(
            @NotBlank String name,
            String description,
            @NotBlank String category,
            @NotNull @DecimalMin("0.01") BigDecimal price,
            @Min(0) int initialStock,
            String imageUrl
    ) {}

    public record AdjustStockRequest(
            int delta,
            String reason
    ) {}

    @GetMapping("/api/products")
    public List<ProductViewEntity> listProducts(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q
    ) {
        return productEventService.getAllProducts().stream()
                .filter(p -> category == null || category.isBlank() || category.equalsIgnoreCase("All") || p.getCategory().equalsIgnoreCase(category))
                .filter(p -> q == null || q.isBlank()
                        || p.getName().toLowerCase().contains(q.toLowerCase())
                        || (p.getDescription() != null && p.getDescription().toLowerCase().contains(q.toLowerCase())))
                .toList();
    }

    @GetMapping("/api/products/{id}")
    public ResponseEntity<ProductViewEntity> getProduct(@PathVariable String id) {
        return productEventService.getProductById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/api/products")
    public ResponseEntity<ProductViewEntity> createProduct(@Valid @RequestBody CreateProductRequest request) {
        ProductViewEntity created = productEventService.createProduct(
                request.name(),
                request.description() == null ? "" : request.description(),
                request.category(),
                request.price(),
                request.initialStock(),
                request.imageUrl() == null ? "" : request.imageUrl()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/api/products/{id}/stock")
    public ResponseEntity<?> adjustStock(@PathVariable String id, @RequestBody AdjustStockRequest request) {
        try {
            ProductViewEntity updated = productEventService.adjustStock(
                    id,
                    request.delta(),
                    request.reason() == null || request.reason().isBlank() ? "Manual stock adjustment" : request.reason()
            );
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/api/products/{id}/events")
    public List<ProductEventEntity> getProductEvents(@PathVariable String id) {
        return productEventService.getEventsForProduct(id);
    }

    @GetMapping("/api/product-events")
    public List<ProductEventEntity> getRecentProductEvents() {
        return productEventService.getRecentEvents();
    }
}
