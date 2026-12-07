package com.ecommerce.order.web;

import com.ecommerce.events.OrderItemDto;
import com.ecommerce.order.service.RedisCartService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/cart")
@CrossOrigin(origins = "*")
public class CartController {

    private final RedisCartService cartService;

    public CartController(RedisCartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping("/{sessionId}")
    public List<OrderItemDto> getCart(@PathVariable String sessionId) {
        return cartService.getCart(sessionId);
    }

    @PostMapping("/{sessionId}/items")
    public List<OrderItemDto> addItem(@PathVariable String sessionId, @RequestBody OrderItemDto item) {
        return cartService.addItem(sessionId, item);
    }

    @DeleteMapping("/{sessionId}/items/{productId}")
    public List<OrderItemDto> removeItem(@PathVariable String sessionId, @PathVariable String productId) {
        return cartService.removeItem(sessionId, productId);
    }

    @DeleteMapping("/{sessionId}")
    public void clearCart(@PathVariable String sessionId) {
        cartService.clearCart(sessionId);
    }
}
