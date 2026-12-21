package com.neighbortrade.module.reservation.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.reservation.repository.ExchangeRepository;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import java.util.List;
import java.util.Map;

import static com.neighbortrade.module.reservation.repository.ExchangeRepository.id;

@Service
public class WaitlistService {
    private final ExchangeRepository db;
    private final AccountAccessService accounts;
    private final NotificationOutboxService outbox;
    private final SnowflakeIdGenerator ids;
    private final TransactionTemplate tx;
    private final boolean jobsEnabled;

    public WaitlistService(ExchangeRepository db, AccountAccessService accounts, NotificationOutboxService outbox,
                           SnowflakeIdGenerator ids, PlatformTransactionManager manager,
                           @Value("${neighbortrade.tasks.enabled:true}") boolean jobsEnabled) {
        this.db = db;
        this.accounts = accounts;
        this.outbox = outbox;
        this.ids = ids;
        this.tx = new TransactionTemplate(manager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.jobsEnabled = jobsEnabled;
    }

    @PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public long join(AuthenticatedUser actor, long product) {
        return tx.execute(status -> {
            var item = lockProduct(product);
        db.one("SELECT p.id FROM products p WHERE p.id=? AND "+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(actor.id()),product);
            if (id(item, "seller_id") == actor.id()) throw new ApiException(ErrorCode.RESERVATION_SELF_NOT_ALLOWED);
            if (!eligible(item)) throw new ApiException(ErrorCode.RESERVATION_PRODUCT_NOT_AVAILABLE);
            if (!db.rows("SELECT id FROM reservations WHERE active_product_id=? AND buyer_id=?", product, actor.id()).isEmpty()) {
                throw new ApiException(ErrorCode.RESERVATION_ALREADY_ACTIVE);
            }
            advanceLocked(product);
            var existing = db.rows("SELECT id FROM reservation_waitlist WHERE product_id=? AND active_buyer_id=?", product, actor.id());
            if (!existing.isEmpty()) return id(existing.get(0), "id");
            long entry = ids.nextId();
            db.change("INSERT INTO reservation_waitlist(id,product_id,buyer_id) VALUES (?,?,?)", entry, product, actor.id());
            advanceLocked(product);
            return entry;
        });
    }

    public List<Map<String, Object>> mine(long buyer, int page) {
        if (page < 0 || page > 10000) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        return db.rows("""
                SELECT w.id,w.product_id,w.status,w.joined_at,w.offered_until,w.reservation_id,p.title
                FROM reservation_waitlist w JOIN products p ON p.id=w.product_id
                WHERE w.buyer_id=? AND %s
                ORDER BY CASE WHEN w.status='OFFERED' THEN 0 WHEN w.status='WAITING' THEN 1 ELSE 2 END,
                         CASE WHEN w.status='OFFERED' THEN w.offered_until END,
                         w.joined_at DESC,w.id DESC
                LIMIT 20 OFFSET ?
                """.formatted(com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(buyer)), buyer, page * 20);
    }

    public void withdraw(long buyer, long entry) {
        tx.executeWithoutResult(status -> {
            var head = owned(buyer, entry);
            long product = id(head, "product_id");
            lockProduct(product);
            // Decide expiry under the product lock, even when the scheduler has not polled yet.
            db.change("""
                    UPDATE reservation_waitlist SET status=CASE
                      WHEN status='OFFERED' AND offered_until<=UTC_TIMESTAMP(3) THEN 'EXPIRED'
                      ELSE 'WITHDRAWN' END
                    WHERE id=? AND status IN ('WAITING','OFFERED')
                    """, entry);
            advanceLocked(product);
        });
    }

    public Map<String, Object> owned(long buyer, long entry) {
        return db.one("SELECT * FROM reservation_waitlist WHERE id=? AND buyer_id=?", entry, buyer);
    }

    /** Caller holds the product lock, which serializes every path that may occupy this item. */
    public void requirePriority(long product, Long buyer, Long entry) {
        advanceLocked(product);
        var offered = db.rows("SELECT id,buyer_id FROM reservation_waitlist WHERE offered_product_id=? FOR UPDATE", product);
        boolean selected = entry != null && !offered.isEmpty() && id(offered.get(0), "id") == entry
                && id(offered.get(0), "buyer_id") == buyer;
        if (entry != null ? !selected : !offered.isEmpty()) throw new ApiException(ErrorCode.WAITLIST_PRIORITY);
    }

    public void claimed(long entry, long reservation) {
        if (db.change("UPDATE reservation_waitlist SET status='CLAIMED',reservation_id=? WHERE id=? AND status='OFFERED'", reservation, entry) != 1) {
            throw new IllegalStateException("Waitlist offer disappeared while locked");
        }
    }

    public void advanceLocked(long product) {
        var item = db.one("SELECT seller_id,listing_status,audit_status,intent_type FROM products WHERE id=? FOR UPDATE", product);
        if (db.rows("SELECT id FROM reservation_waitlist WHERE product_id=? AND status IN ('WAITING','OFFERED') LIMIT 1 FOR UPDATE",product).isEmpty()) return;
        db.change("UPDATE reservation_waitlist SET status='EXPIRED' WHERE product_id=? AND status='OFFERED' AND offered_until<=UTC_TIMESTAMP(3)", product);
        if (!eligible(item)) {
            db.change("UPDATE reservation_waitlist SET status='CLOSED' WHERE product_id=? AND status IN ('WAITING','OFFERED')", product);
            return;
        }
        if (!db.rows("SELECT id FROM reservations WHERE active_product_id=? FOR UPDATE", product).isEmpty()) return;
        var offered = db.rows("SELECT id,buyer_id FROM reservation_waitlist WHERE offered_product_id=? FOR UPDATE", product);
        if (!offered.isEmpty()) {
            var entry = offered.get(0);
            if (accounts.access(id(entry, "buyer_id")).canTrade()) return;
            db.change("UPDATE reservation_waitlist SET status='CLOSED' WHERE id=?", id(entry, "id"));
        }
        for (var candidate : db.rows("SELECT id,buyer_id FROM reservation_waitlist WHERE product_id=? AND status='WAITING' ORDER BY joined_at,id FOR UPDATE", product)) {
            long entry = id(candidate, "id");
            long buyer = id(candidate, "buyer_id");
            if (!accounts.access(buyer).canTrade()) {
                db.change("UPDATE reservation_waitlist SET status='CLOSED' WHERE id=?", entry);
                continue;
            }
            db.change("UPDATE reservation_waitlist SET status='OFFERED',offered_until=DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 30 MINUTE) WHERE id=?", entry);
            outbox.publishBusiness("PRODUCT", product, buyer, "WAITLIST_OFFERED", "商品候补轮到你了",
                    "请在「我的候补」查看截止时间并确认预约。", "waitlist-offer:" + entry);
            return;
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void poll() {
        if (jobsEnabled) advanceDueOffers();
    }

    public void advanceDueOffers() {
        var due = db.rows("""
                SELECT DISTINCT w.product_id FROM reservation_waitlist w JOIN products p ON p.id=w.product_id
                WHERE (w.status='OFFERED' AND w.offered_until<=UTC_TIMESTAMP(3))
                  OR (w.status IN ('WAITING','OFFERED') AND (p.listing_status<>'LISTED' OR p.audit_status<>'APPROVED' OR p.intent_type='EXCHANGE'))
                  OR (w.status='WAITING' AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.active_product_id=w.product_id)
                      AND NOT EXISTS (SELECT 1 FROM reservation_waitlist granted WHERE granted.offered_product_id=w.product_id))
                ORDER BY w.product_id LIMIT 50
                """);
        for (var row : due) {
            long product = id(row, "product_id");
            ReservationTransactionRetry.execute(() -> tx.execute(status -> { advanceLocked(product); return null; }));
        }
    }

    private Map<String, Object> lockProduct(long product) {
        return db.one("SELECT seller_id,listing_status,audit_status,intent_type FROM products WHERE id=? FOR UPDATE", product);
    }

    private boolean eligible(Map<String, Object> product) {
        return "LISTED".equals(product.get("listing_status")) && "APPROVED".equals(product.get("audit_status"))
                && !"EXCHANGE".equals(product.get("intent_type")) && accounts.access(id(product, "seller_id")).canTrade();
    }
}
