package com.neighbortrade.module.reservation.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.contract.ReservationGroupPort;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.reservation.repository.ExchangeRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.neighbortrade.module.reservation.repository.ExchangeRepository.id;
import static com.neighbortrade.module.reservation.repository.ExchangeRepository.time;

@Service
public class HandoverService {
    private final ExchangeRepository db;
    private final ReservationGroupPort groups;
    private final SnowflakeIdGenerator ids;

    public HandoverService(ExchangeRepository db, ReservationGroupPort groups, SnowflakeIdGenerator ids) {
        this.db = db;
        this.groups = groups;
        this.ids = ids;
    }

    public List<Map<String,Object>> schedule(long actor) {
        return db.rows("""
                SELECT a.id,a.reservation_id,a.handover_at,COALESCE(a.handover_end_at,DATE_ADD(a.handover_at, INTERVAL 30 MINUTE)) AS handover_end_at,
                       a.handover_location,p.title
                FROM trade_arrangements a JOIN reservations r ON r.id=a.reservation_id JOIN products p ON p.id=r.product_id
                WHERE a.status='CONFIRMED' AND a.trade_method='IN_PERSON' AND a.handover_at IS NOT NULL
                  AND r.status IN ('ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW') AND (r.buyer_id=? OR r.seller_id=?)
                  AND COALESCE(a.handover_end_at,DATE_ADD(a.handover_at, INTERVAL 30 MINUTE))>=UTC_TIMESTAMP(3)
                ORDER BY a.handover_at,a.id LIMIT 100
                """,actor,actor);
    }

    public List<Map<String,Object>> events(AuthenticatedUser actor,long reservation) {
        var head = db.one("SELECT buyer_id,seller_id FROM reservations WHERE id=?", reservation);
        if (!participant(actor,head) && !actor.roles().contains("ADMIN")) throw new ApiException(ErrorCode.FORBIDDEN);
        return db.rows("""
                SELECT e.*,a.version_no,a.handover_at FROM trade_handover_events e
                JOIN trade_arrangements a ON a.id=e.arrangement_id
                WHERE a.reservation_id=? ORDER BY e.recorded_at,e.id
                """, reservation);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long record(AuthenticatedUser actor,long reservation,long expectedArrangement,String type,String notes) {
        var trade = lockTrade(reservation);
        if (!participant(actor,trade)) throw new ApiException(ErrorCode.FORBIDDEN);
        if (!Set.of("CHECK_IN","NO_SHOW").contains(type)) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var active = db.one("SELECT * FROM trade_arrangements WHERE reservation_id=? AND status='CONFIRMED' FOR UPDATE", reservation);
        if (id(active,"id") != expectedArrangement || !"IN_PERSON".equals(active.get("trade_method"))
                || active.get("handover_at") == null) throw new ApiException(ErrorCode.TRADE_ARRANGEMENT_VERSION_CONFLICT);
        long consent = id(db.one("""
                SELECT id FROM trade_arrangements WHERE reservation_id=? AND version_no<=?
                AND is_key_change=1 AND confirmed_at IS NOT NULL ORDER BY version_no DESC LIMIT 1
                """, reservation, active.get("version_no")), "id");
        var existing = db.rows("SELECT id FROM trade_handover_events WHERE arrangement_id=? AND actor_id=? AND event_type=?",consent,actor.id(),type);
        if (!existing.isEmpty()) return id(existing.get(0),"id");
        if (!Set.of("ACCEPTED","CANCEL_PENDING","PLATFORM_REVIEW").contains(trade.get("status"))) {
            throw new ApiException(ErrorCode.RESERVATION_STATE_CONFLICT);
        }
        var start = time(active,"handover_at");
        var end = active.get("handover_end_at")==null ? start.plusMinutes(30) : time(active,"handover_end_at");
        LocalDateTime now = db.now();
        if ("CHECK_IN".equals(type) && (now.isBefore(start.minusMinutes(15)) || !now.isBefore(end))) {
            throw new ApiException(ErrorCode.CONFLICT,"Check-in is allowed from 15 minutes before handover until the interval ends");
        }
        if ("NO_SHOW".equals(type) && (now.isBefore(end) || !now.isBefore(end.plusHours(48))
                || notes == null || notes.isBlank())) {
            throw new ApiException(ErrorCode.CONFLICT,"Submit a statement within 48 hours after the handover ends");
        }
        long event = ids.nextId();
        db.change("INSERT INTO trade_handover_events(id,arrangement_id,actor_id,event_type,notes,recorded_at) VALUES (?,?,?,?,?,?)",
                event,consent,actor.id(),type,notes,now);
        return event;
    }

    /** Caller has already locked the governing case and its reservation. */
    public long reviewLocked(AuthenticatedUser actor,long reservation,long report,String outcome,String notes) {
        if (!actor.roles().contains("ADMIN")) throw new ApiException(ErrorCode.FORBIDDEN);
        if (!Set.of("SUPPORTED","NOT_SUPPORTED","INSUFFICIENT").contains(outcome)) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var row = db.one("""
                SELECT e.arrangement_id FROM trade_handover_events e JOIN trade_arrangements a ON a.id=e.arrangement_id
                WHERE e.id=? AND e.event_type='NO_SHOW' AND a.reservation_id=? FOR UPDATE
                """, report,reservation);
        if (!db.rows("SELECT id FROM trade_handover_events WHERE report_id=? FOR UPDATE",report).isEmpty()) throw new ApiException(ErrorCode.CONFLICT);
        long review = ids.nextId();
        db.change("INSERT INTO trade_handover_events(id,arrangement_id,actor_id,event_type,report_id,outcome,notes) VALUES (?,?,?,'REVIEW',?,?,?)",
                review,id(row,"arrangement_id"),actor.id(),report,outcome,notes);
        return review;
    }

    private Map<String,Object> lockTrade(long reservation) {
        var head = db.one("SELECT product_id FROM reservations WHERE id=?",reservation);
        groups.lockGroup(reservation);
        db.one("SELECT id FROM products WHERE id=? FOR UPDATE",id(head,"product_id"));
        return db.one("SELECT buyer_id,seller_id,status FROM reservations WHERE id=? FOR UPDATE",reservation);
    }

    private boolean participant(AuthenticatedUser actor,Map<String,Object> trade) {
        return actor.id() == id(trade,"buyer_id") || actor.id() == id(trade,"seller_id");
    }
}
