package com.neighbortrade.module.product.domain;

import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.user.entity.UserStatus;
import org.springframework.stereotype.Component;

/**
 * Single source of truth for public product visibility.
 *
 * <p>The SQL fragment is shared by the public list query. Product detail and
 * image access use the same status checks through {@link #isPubliclyVisible}.
 * The fragment relies on aliases {@code p}, {@code s}, {@code c} and must stay
 * in sync with the Java rule below; tests cover list, detail and image paths.</p>
 */
@Component
public class ProductVisibilityPolicy {

    public static final String PUBLIC_VISIBILITY_SQL = """
            p.audit_status = 'APPROVED'
            AND p.listing_status = 'LISTED'
            AND s.status = 'ACTIVE'
            AND c.is_active = 1
            AND NOT EXISTS (
                SELECT 1 FROM reservations completed_r
                WHERE completed_r.product_id = p.id
                  AND completed_r.status = 'COMPLETED'
            )
            """;

    private final ProductStatePolicy statePolicy;

    public ProductVisibilityPolicy(ProductStatePolicy statePolicy) {
        this.statePolicy = statePolicy;
    }

    public boolean isPubliclyVisible(ProductVisibilitySnapshot snapshot) {
        return !snapshot.hasCompletedReservation()
                && statePolicy.isPubliclyVisible(
                snapshot.auditStatus(),
                snapshot.listingStatus(),
                snapshot.sellerStatus(),
                snapshot.categoryPublic());
    }

    public Availability availability(boolean hasActiveReservation) {
        return statePolicy.availability(hasActiveReservation);
    }

    public record ProductVisibilitySnapshot(
            AuditStatus auditStatus,
            ListingStatus listingStatus,
            UserStatus sellerStatus,
            boolean categoryPublic,
            boolean hasCompletedReservation
    ) {
    }
}