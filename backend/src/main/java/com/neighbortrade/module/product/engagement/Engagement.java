package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class Engagement {
    private Engagement() {}

    public record Choice(Boolean enabled) {
        public boolean value() { check(enabled != null); return enabled; }
    }
    public record Batch(List<Long> productIds) {}
    public record Term(String keyword) {}
    public record Counters(long productId, long sellerId, String displayName, boolean favorite,
                           boolean alert, long favorites, long views) {}
    public record Entry(long productId, String status, Instant savedAt, String title, BigDecimal price,
                        String conditionCode, String intentType, String locationText, String coverImageUrl,
                        boolean favorite, boolean alert) {}
    public record Suggestion(long productId, String title, BigDecimal price, String intentType,
                             String coverImageUrl, int score) {}
    public record Day(LocalDate date, long views, long additions) {}
    public record Rank(long productId, String title, long count) {}
    public record Sales(long ordinary, long waitlist, long bundles, long exchanges, long completed) {
        public long getReservations() { return ordinary + waitlist + bundles; }
    }
    public record Dashboard(long listed, long views, long favorites, Sales sales, List<Day> trend,
                            Rank mostViewed, Rank mostSaved) {}
    public record ItemStats(long productId, long views, long lastWeek, long favorites, long reservations) {}

    static void check(boolean ok) {
        if (!ok) throw new ApiException(ErrorCode.VALIDATION_ERROR);
    }

    static List<Long> ids(List<Long> values) {
        check(values != null && !values.isEmpty() && values.size() <= 50
                && values.stream().allMatch(id -> id != null && id > 0));
        return values.stream().distinct().sorted().toList();
    }

    static String keyword(String raw) {
        check(raw != null && raw.length() <= 200);
        String value = raw.strip().replaceAll("\\s+", " ");
        check(value.length() <= 100 && value.codePoints().anyMatch(Character::isLetterOrDigit)
                && value.codePoints().noneMatch(Character::isISOControl));
        return value;
    }
}
