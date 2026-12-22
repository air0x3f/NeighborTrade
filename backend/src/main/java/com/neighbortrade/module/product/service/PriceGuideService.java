package com.neighbortrade.module.product.service;

import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.repository.ProductReadRepository;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PriceGuideService {
    private final ProductReadRepository products;
    private final CategoryService categories;

    public PriceGuideService(ProductReadRepository products, CategoryService categories) {
        this.products = products;
        this.categories = categories;
    }

    public record Guide(String basis, String band, BigDecimal lower, BigDecimal median, BigDecimal upper) {}

    @Transactional(readOnly=true)
    public Guide calculate(long categoryId, ConditionCode condition) {
        var values = categories.getPublicCategoryIds().contains(categoryId)
                ? products.publicPrices(categoryId, condition) : java.util.List.<BigDecimal>of();
        int n = values.size();
        return n < 10 ? new Guide("LISTING", "INSUFFICIENT", null, null, null)
                : new Guide("LISTING", n < 30 ? "10–29" : "30+",
                percentile(values, 1), percentile(values, 2), percentile(values, 3));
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
