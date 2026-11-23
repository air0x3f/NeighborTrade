package com.neighbortrade.module.product.repository;

import com.neighbortrade.module.product.entity.ProductAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductAuditRepository extends JpaRepository<ProductAudit, Long> {

    List<ProductAudit> findByProductIdOrderByAuditRoundDesc(Long productId);
}