package com.neighbortrade.module.reservation.domain;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;

/** Material terms require bilateral consent; only notes may change without renewed consent. */
public record TradeArrangementTerms(
        String tradeMethod,
        LocalDateTime handoverAt,
        String handoverLocation,
        String shippingAddress,
        String contactNote,
        String importantTerms,
        String notes,
        LocalDateTime handoverEndAt
) {
    public TradeArrangementTerms(String method, LocalDateTime at, String location, String address,
                                 String contact, String important, String notes) {
        this(method, at, location, address, contact, important, notes, null);
    }

    public static TradeArrangementTerms fromInput(String method, Instant at, String location,
            String address, String contact, String important, String notes) {
        return fromInput(method, at, location, address, contact, important, notes, null);
    }

    public static TradeArrangementTerms fromInput(String method, Instant at, String location,
            String address, String contact, String important, String notes, Instant endAt) {
        if (method == null || !Set.of("IN_PERSON", "MAIL").contains(method)) {
            throw new IllegalArgumentException("tradeMethod must be IN_PERSON or MAIL");
        }
        String normalizedLocation = text(location, 255);
        String normalizedAddress = text(address, 500);
        if ("IN_PERSON".equals(method) && normalizedLocation == null) {
            throw new IllegalArgumentException("handoverLocation is required for IN_PERSON");
        }
        if ("MAIL".equals(method) && normalizedAddress == null) {
            throw new IllegalArgumentException("shippingAddress is required for MAIL");
        }
        LocalDateTime start = utc(at);
        LocalDateTime end = utc(endAt);
        if (end != null && (!"IN_PERSON".equals(method) || start == null || !end.isAfter(start) || end.isAfter(start.plusHours(24)))) {
            throw new IllegalArgumentException("Invalid handover interval");
        }
        return new TradeArrangementTerms(method, start, normalizedLocation, normalizedAddress, text(contact, 255),
                text(important, 10000), text(notes, 10000), end);
    }

    private static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    public boolean sameMaterialTerms(TradeArrangementTerms other) {
        return other != null
                && Objects.equals(tradeMethod, other.tradeMethod)
                && Objects.equals(handoverAt, other.handoverAt)
                && Objects.equals(handoverEndAt, other.handoverEndAt)
                && Objects.equals(handoverLocation, other.handoverLocation)
                && Objects.equals(shippingAddress, other.shippingAddress)
                && Objects.equals(contactNote, other.contactNote)
                && Objects.equals(importantTerms, other.importantTerms);
    }

    private static String text(String value, int limit) {
        if (value == null) return null;
        if (value.length() > limit) throw new IllegalArgumentException("Trade arrangement field exceeds its length limit");
        String normalized = value.strip();
        return normalized.isEmpty() ? null : normalized;
    }
}
