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

    /** The only interpolated value is a server-side numeric principal. */
    public static String scope() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        long user = auth != null && auth.getPrincipal() instanceof com.neighbortrade.security.authentication.AuthenticatedUser u ? u.id() : 0;
        return scope(user);
    }
    public static String scope(long user) {
        return " (p.members_only=0 OR EXISTS(SELECT 1 FROM space_members sm JOIN local_spaces ls ON ls.id=sm.space_id AND ls.active=1 WHERE sm.space_id=p.space_id AND sm.state='JOINED' AND sm.user_id="+user+")) ";
    }
    public static String visible() {return PUBLIC_VISIBILITY_SQL+" AND "+scope();}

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