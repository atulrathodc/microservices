package com.ecommerce.order.readmodel;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OrderViewRepository extends JpaRepository<OrderViewEntity, String> {
    List<OrderViewEntity> findAllByOrderByCreatedAtDesc();
}
