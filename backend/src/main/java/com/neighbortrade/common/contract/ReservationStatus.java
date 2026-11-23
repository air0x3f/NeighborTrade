package com.neighbortrade.common.contract;

import java.util.Arrays;
import java.util.List;

/**
 * Shared immutable status vocabulary matching reservations.status in frozen V3.
 *
 * <p>The active statuses are the only statuses for which
 * reservations.active_product_id is non-null. Terminal statuses release the
 * product's active reservation slot.</p>
 */
public enum ReservationStatus {
    PENDING(true),
    ACCEPTED(true),
    CANCEL_PENDING(true),
    PLATFORM_REVIEW(true),
    REJECTED(false),
    EXPIRED(false),
    CANCELLED(false),
    COMPLETED(false),
    FORCE_TERMINATED(false);

    private final boolean occupying;

    ReservationStatus(boolean occupying) {
        this.occupying = occupying;
    }

    public boolean isOccupying() {
        return occupying;
    }

    public static List<String> occupyingCodes() {
        return Arrays.stream(values())
                .filter(ReservationStatus::isOccupying)
                .map(Enum::name)
                .toList();
    }
}
