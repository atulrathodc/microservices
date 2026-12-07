package com.ecommerce.product.readmodel;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProductViewRepository extends JpaRepository<ProductViewEntity, String> {
    List<ProductViewEntity> findByCategoryIgnoreCase(String category);
}
