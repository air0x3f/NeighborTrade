package com.neighbortrade.module.reservation;

import com.neighbortrade.module.reservation.domain.TradeArrangementTerms;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import java.time.Instant;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.*;

class TradeArrangementTermsTest {
    private static final Instant TIME = Instant.parse("2027-01-10T03:00:00Z");
    private static TradeArrangementTerms base() {
        return TradeArrangementTerms.fromInput("IN_PERSON", TIME, "meeting point", "backup address", "contact", "terms", "notes");
    }

    static Stream<TradeArrangementTerms> materialChanges() {
        var row = base();
        return Stream.of(
                new TradeArrangementTerms("MAIL", row.handoverAt(), row.handoverLocation(), row.shippingAddress(), row.contactNote(), row.importantTerms(), row.notes()),
                new TradeArrangementTerms(row.tradeMethod(), row.handoverAt().plusHours(1), row.handoverLocation(), row.shippingAddress(), row.contactNote(), row.importantTerms(), row.notes()),
                new TradeArrangementTerms(row.tradeMethod(), row.handoverAt(), "another location", row.shippingAddress(), row.contactNote(), row.importantTerms(), row.notes()),
                new TradeArrangementTerms(row.tradeMethod(), row.handoverAt(), row.handoverLocation(), "another address", row.contactNote(), row.importantTerms(), row.notes()),
                new TradeArrangementTerms(row.tradeMethod(), row.handoverAt(), row.handoverLocation(), row.shippingAddress(), "new contact", row.importantTerms(), row.notes()),
                new TradeArrangementTerms(row.tradeMethod(), row.handoverAt(), row.handoverLocation(), row.shippingAddress(), row.contactNote(), "new obligations", row.notes()));
    }

    @ParameterizedTest @MethodSource("materialChanges")
    void changingAnyMaterialFieldRequiresNewConsent(TradeArrangementTerms changed) {
        assertThat(base().sameMaterialTerms(changed)).isFalse();
    }

    @Test void notesAloneDoNotChangeMaterialTerms() {
        var changed = TradeArrangementTerms.fromInput("IN_PERSON", TIME, "meeting point", "backup address", "contact", "terms", "new notes");
        assertThat(base().sameMaterialTerms(changed)).isTrue();
    }
    @Test void identicalMaterialTermsCompareEqual() { assertThat(base().sameMaterialTerms(base())).isTrue(); }
    @Test void missingSourceCannotSupplyConsent() { assertThat(base().sameMaterialTerms(null)).isFalse(); }
    @Test void blankOptionalValuesAndOuterWhitespaceAreNormalized() {
        var value = TradeArrangementTerms.fromInput("IN_PERSON", null, " point ", " ", null, "\t", " note ");
        assertThat(value.handoverLocation()).isEqualTo("point");
        assertThat(value.shippingAddress()).isNull();
        assertThat(value.importantTerms()).isNull();
        assertThat(value.notes()).isEqualTo("note");
    }
    @Test void timestampsUseTheDatabaseMillisecondPrecision() {
        var value = TradeArrangementTerms.fromInput("IN_PERSON", TIME.plusNanos(123456789), "point", null, null, null, null);
        assertThat(value.handoverAt().getNano()).isEqualTo(123000000);
    }
    @Test void inPersonRequiresNonblankLocation() {
        assertThatThrownBy(() -> TradeArrangementTerms.fromInput("IN_PERSON", TIME, " ", null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void mailRequiresNonblankAddress() {
        assertThatThrownBy(() -> TradeArrangementTerms.fromInput("MAIL", null, null, " ", null, null, null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void unsupportedMethodIsNotEnabledByTheDdlEnum() {
        assertThatThrownBy(() -> TradeArrangementTerms.fromInput("OTHER", null, "point", null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void oversizedTextIsRejectedBeforeWritingToMysql() {
        assertThatThrownBy(() -> TradeArrangementTerms.fromInput("MAIL", null, null, "x".repeat(501), null, null, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
