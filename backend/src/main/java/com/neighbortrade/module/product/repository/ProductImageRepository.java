package com.neighbortrade.module.product.repository;

import com.neighbortrade.module.product.entity.ProductImage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductImageRepository extends JpaRepository<ProductImage, Long> {

    Optional<ProductImage> findByIdAndProductId(Long id, Long productId);

    List<ProductImage> findByProductIdOrderBySortOrderAscIdAsc(Long productId);
}