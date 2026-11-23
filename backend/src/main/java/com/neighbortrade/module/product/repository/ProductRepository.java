package com.neighbortrade.module.product.repository;

import com.neighbortrade.module.product.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, Long> {
}