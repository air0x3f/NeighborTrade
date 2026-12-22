package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.service.PriceGuideService;
import com.neighbortrade.module.product.service.PriceGuideService.Guide;
import org.springframework.web.bind.annotation.*;

@RestController
public class PriceGuideController {
    private final PriceGuideService service;

    public PriceGuideController(PriceGuideService service) {
        this.service = service;
    }

    @GetMapping("/api/my/price-guide")
    public ApiResponse<Guide> guide(@RequestParam long categoryId, @RequestParam ConditionCode condition) {
        return ApiResponse.success(service.calculate(categoryId,condition));
    }
}
