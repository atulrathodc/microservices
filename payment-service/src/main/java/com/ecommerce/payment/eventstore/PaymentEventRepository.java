package com.ecommerce.payment.eventstore;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PaymentEventRepository extends JpaRepository<PaymentEventEntity, String> {
    List<PaymentEventEntity> findByAggregateIdOrderByVersionAsc(String aggregateId);
}
