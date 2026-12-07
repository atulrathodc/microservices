package com.ecommerce.order.eventstore;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OrderEventRepository extends JpaRepository<OrderEventEntity, String> {
    List<OrderEventEntity> findByAggregateIdOrderByVersionAsc(String aggregateId);
    List<OrderEventEntity> findTop50ByOrderByOccurredAtDesc();
}
