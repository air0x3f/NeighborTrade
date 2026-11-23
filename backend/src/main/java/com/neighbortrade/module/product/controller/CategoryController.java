package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.product.dto.CategoryNodeResponse;
import com.neighbortrade.module.product.service.CategoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping("/tree")
    public ApiResponse<List<CategoryNodeResponse>> tree() {
        return ApiResponse.success(categoryService.getPublicTree());
    }
}