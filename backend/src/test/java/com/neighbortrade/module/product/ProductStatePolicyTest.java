package com.neighbortrade.module.product;

import com.neighbortrade.module.product.domain.ProductStatePolicy;
import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.module.user.entity.UserStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProductStatePolicyTest {

    private final ProductStatePolicy statePolicy = new ProductStatePolicy();
    private final ProductVisibilityPolicy visibilityPolicy =
            new ProductVisibilityPolicy(statePolicy);

    @Test
    void approvedListedActiveSellerAndActiveCategoryIsFree() {
        assertThat(visible(AuditStatus.APPROVED, ListingStatus.LISTED, UserStatus.ACTIVE, true)).isTrue();
        assertThat(statePolicy.availability(false)).isEqualTo(Availability.FREE);
    }

    @Test
    void pendingReservationMakesProductReserved() {
        assertThat(statePolicy.isOccupying(ReservationStatus.PENDING)).isTrue();
        assertThat(statePolicy.availability(true)).isEqualTo(Availability.RESERVED);
    }

    @Test
    void acceptedReservationMakesProductReserved() {
        assertThat(statePolicy.isOccupying(ReservationStatus.ACCEPTED)).isTrue();
        assertThat(statePolicy.availability(true)).isEqualTo(Availability.RESERVED);
    }

    @Test
    void cancelPendingReservationStillOccupiesProduct() {
        assertThat(statePolicy.isOccupying(ReservationStatus.CANCEL_PENDING)).isTrue();
        assertThat(statePolicy.availability(true)).isEqualTo(Availability.RESERVED);
    }

    @Test
    void platformReviewReservationStillOccupiesProduct() {
        assertThat(statePolicy.isOccupying(ReservationStatus.PLATFORM_REVIEW)).isTrue();
        assertThat(statePolicy.availability(true)).isEqualTo(Availability.RESERVED);
    }

    @Test
    void cancelledReservationNoLongerOccupiesProduct() {
        assertThat(statePolicy.isOccupying(ReservationStatus.CANCELLED)).isFalse();
        assertThat(statePolicy.availability(false)).isEqualTo(Availability.FREE);
    }

    @Test
    void completedReservationCorrespondsToNonPublicSoldProduct() {
        assertThat(statePolicy.isOccupying(ReservationStatus.COMPLETED)).isFalse();
        assertThat(visible(AuditStatus.APPROVED, ListingStatus.SOLD, UserStatus.ACTIVE, true)).isFalse();
        assertThat(statePolicy.isSold(ListingStatus.SOLD)).isTrue();
    }

    @Test
    void pendingAuditIsNotPublic() {
        assertThat(visible(AuditStatus.PENDING, ListingStatus.LISTED, UserStatus.ACTIVE, true)).isFalse();
    }

    @Test
    void rejectedProductIsNotPublic() {
        assertThat(visible(AuditStatus.REJECTED, ListingStatus.LISTED, UserStatus.ACTIVE, true)).isFalse();
    }

    @Test
    void delistedProductIsNotPublic() {
        assertThat(visible(AuditStatus.APPROVED, ListingStatus.DELISTED, UserStatus.ACTIVE, true)).isFalse();
    }

    @Test
    void bannedSellerProductIsNotPublic() {
        assertThat(visible(AuditStatus.APPROVED, ListingStatus.LISTED, UserStatus.BANNED, true)).isFalse();
    }

    @Test
    void inactiveCategoryProductIsNotPublic() {
        assertThat(visible(AuditStatus.APPROVED, ListingStatus.LISTED, UserStatus.ACTIVE, false)).isFalse();
    }

    @Test
    void draftAndSoldAreNotPublic() {
        assertThat(visible(AuditStatus.APPROVED, ListingStatus.DRAFT, UserStatus.ACTIVE, true)).isFalse();
        assertThat(visible(AuditStatus.APPROVED, ListingStatus.SOLD, UserStatus.ACTIVE, true)).isFalse();
    }

    @Test
    void completedReservationFlagHidesAnOtherwiseVisibleProduct() {
        assertThat(visibilityPolicy.isPubliclyVisible(
                new ProductVisibilityPolicy.ProductVisibilitySnapshot(
                        AuditStatus.APPROVED,
                        ListingStatus.LISTED,
                        UserStatus.ACTIVE,
                        true,
                        true)))
                .isFalse();
    }

    @Test
    void onlyApprovedAndEditableStatesAreListable() {
        assertThat(statePolicy.canBeListed(AuditStatus.APPROVED, ListingStatus.DRAFT)).isTrue();
        assertThat(statePolicy.canBeListed(AuditStatus.APPROVED, ListingStatus.DELISTED)).isTrue();
        assertThat(statePolicy.canBeListed(AuditStatus.PENDING, ListingStatus.DRAFT)).isFalse();
        assertThat(statePolicy.canBeListed(AuditStatus.APPROVED, ListingStatus.LISTED)).isFalse();
        assertThat(statePolicy.isEditable(ListingStatus.LISTED)).isFalse();
        assertThat(statePolicy.isEditable(ListingStatus.SOLD)).isFalse();
    }

    private boolean visible(AuditStatus audit,
                            ListingStatus listing,
                            UserStatus seller,
                            boolean categoryPublic) {
        return visibilityPolicy.isPubliclyVisible(
                new ProductVisibilityPolicy.ProductVisibilitySnapshot(
                        audit, listing, seller, categoryPublic, false));
    }
}