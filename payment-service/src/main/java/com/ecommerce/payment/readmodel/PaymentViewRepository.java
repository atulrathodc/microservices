package com.ecommerce.payment.readmodel;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PaymentViewRepository extends JpaRepository<PaymentViewEntity, String> {
    Optional<PaymentViewEntity> findByOrderId(String orderId);
    List<PaymentViewEntity> findAllByOrderByProcessedAtDesc();
}
