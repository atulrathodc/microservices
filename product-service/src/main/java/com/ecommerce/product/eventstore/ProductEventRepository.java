package com.ecommerce.product.eventstore;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProductEventRepository extends JpaRepository<ProductEventEntity, String> {
    List<ProductEventEntity> findByAggregateIdOrderByVersionAsc(String aggregateId);
    List<ProductEventEntity> findTop50ByOrderByOccurredAtDesc();
}
