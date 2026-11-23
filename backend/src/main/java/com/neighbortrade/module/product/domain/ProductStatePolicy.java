package com.neighbortrade.module.product.domain;

import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.module.user.entity.UserStatus;
import org.springframework.stereotype.Component;

/**
 * Pure product state rules. No persistence, no transactions, no HTTP.
 *
 * <p>The three concerns remain independent:
 * audit status, listing status, and reservation occupancy. Availability is
 * derived from reservations and is never a products column.</p>
 */
@Component
public class ProductStatePolicy {

    public boolean isPubliclyVisible(AuditStatus auditStatus,
                                     ListingStatus listingStatus,
                                     UserStatus sellerStatus,
                                     boolean categoryPublic) {
        return auditStatus == AuditStatus.APPROVED
                && listingStatus == ListingStatus.LISTED
                && sellerStatus == UserStatus.ACTIVE
                && categoryPublic;
    }

    public Availability availability(boolean hasActiveReservation) {
        return hasActiveReservation ? Availability.RESERVED : Availability.FREE;
    }

    public boolean isOccupying(ReservationStatus status) {
        return status != null && status.isOccupying();
    }

    public boolean isPendingAudit(AuditStatus auditStatus) {
        return auditStatus == AuditStatus.PENDING;
    }

    public boolean isApproved(AuditStatus auditStatus) {
        return auditStatus == AuditStatus.APPROVED;
    }

    /**
     * Edits are permitted only before the product is publicly listed and never
     * after SOLD. Reservation checks are separate and must be applied by the
     * write service inside the product row lock.
     */
    public boolean isEditable(ListingStatus listingStatus) {
        return listingStatus == ListingStatus.DRAFT || listingStatus == ListingStatus.DELISTED;
    }

    public boolean canBeListed(AuditStatus auditStatus, ListingStatus listingStatus) {
        return auditStatus == AuditStatus.APPROVED
                && (listingStatus == ListingStatus.DRAFT || listingStatus == ListingStatus.DELISTED);
    }

    public boolean isSold(ListingStatus listingStatus) {
        return listingStatus == ListingStatus.SOLD;
    }
}