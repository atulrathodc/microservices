package com.ecommerce.order.service;

import com.ecommerce.events.OrderItemDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Service
public class RedisCartService {

    private static final Logger log = LoggerFactory.getLogger(RedisCartService.class);
    private static final String CART_PREFIX = "cart:";
    private static final Duration CART_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisCartService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public List<OrderItemDto> getCart(String sessionId) {
        try {
            String raw = redisTemplate.opsForValue().get(CART_PREFIX + sessionId);
            if (raw == null || raw.isBlank()) {
                return new ArrayList<>();
            }
            return objectMapper.readValue(raw, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Failed to read cart from Redis for session {}: {}", sessionId, e.getMessage());
            return new ArrayList<>();
        }
    }

    public List<OrderItemDto> addItem(String sessionId, OrderItemDto item) {
        List<OrderItemDto> current = new ArrayList<>(getCart(sessionId));
        boolean updated = false;
        for (int i = 0; i < current.size(); i++) {
            OrderItemDto existing = current.get(i);
            if (existing.productId().equals(item.productId())) {
                int newQty = existing.quantity() + item.quantity();
                if (newQty <= 0) {
                    current.remove(i);
                } else {
                    current.set(i, new OrderItemDto(existing.productId(), existing.productName(), newQty, existing.unitPrice()));
                }
                updated = true;
                break;
            }
        }
        if (!updated && item.quantity() > 0) {
            current.add(item);
        }
        saveCart(sessionId, current);
        return current;
    }

    public List<OrderItemDto> removeItem(String sessionId, String productId) {
        List<OrderItemDto> current = new ArrayList<>(getCart(sessionId));
        current.removeIf(item -> item.productId().equals(productId));
        saveCart(sessionId, current);
        return current;
    }

    public void clearCart(String sessionId) {
        try {
            redisTemplate.delete(CART_PREFIX + sessionId);
        } catch (Exception e) {
            log.warn("Failed to clear Redis cart for session {}: {}", sessionId, e.getMessage());
        }
    }

    private void saveCart(String sessionId, List<OrderItemDto> items) {
        try {
            redisTemplate.opsForValue().set(CART_PREFIX + sessionId, objectMapper.writeValueAsString(items), CART_TTL);
        } catch (Exception e) {
            log.warn("Failed to write cart to Redis for session {}: {}", sessionId, e.getMessage());
        }
    }
}
