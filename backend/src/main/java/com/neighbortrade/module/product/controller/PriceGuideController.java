package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.repository.ProductReadRepository;
import com.neighbortrade.module.product.service.CategoryService;
import java.math.BigDecimal;
import org.springframework.web.bind.annotation.*;

@RestController
public class PriceGuideController {
    private final ProductReadRepository products;
    private final CategoryService categories;

    public PriceGuideController(ProductReadRepository products, CategoryService categories) {
        this.products = products;
        this.categories = categories;
    }

    public record Guide(String basis, String band, BigDecimal lower, BigDecimal median, BigDecimal upper) {}

    @GetMapping("/api/my/price-guide")
    public ApiResponse<Guide> guide(@RequestParam long categoryId, @RequestParam ConditionCode condition) {
        var values = categories.getPublicCategoryIds().contains(categoryId)
                ? products.publicPrices(categoryId, condition) : java.util.List.<BigDecimal>of();
        int n = values.size();
        return ApiResponse.success(n < 10 ? new Guide("LISTING", "INSUFFICIENT", null, null, null)
                : new Guide("LISTING", n < 30 ? "10–29" : "30+",
                percentile(values, 1), percentile(values, 2), percentile(values, 3)));
    }

    private static BigDecimal percentile(java.util.List<BigDecimal> values, int q) {
        int rank = (values.size() - 1) * q;
        int i = rank / 4;
        var low = values.get(i);
        var high = values.get((rank + 3) / 4);
        return low.add(high.subtract(low).multiply(BigDecimal.valueOf(rank % 4))
                .divide(BigDecimal.valueOf(4))).setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
