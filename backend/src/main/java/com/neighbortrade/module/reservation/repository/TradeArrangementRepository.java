package com.neighbortrade.module.reservation.repository;

import com.neighbortrade.module.reservation.domain.TradeArrangementTerms;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** V3 persistence. The service owns transactions and locks product/reservation before these rows. */
@Repository
public class TradeArrangementRepository {
    private static final String SELECT = """
            SELECT id,reservation_id,version_no,status,trade_method,handover_at,handover_location,
                   shipping_address,contact_note,important_terms,notes,is_key_change,created_by,
                   buyer_confirmed_at,seller_confirmed_at,confirmed_at,superseded_at,rejection_reason,
                   created_at,updated_at,handover_end_at FROM trade_arrangements
            """;
    private final JdbcTemplate jdbc;

    public TradeArrangementRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Long spotId(long arrangement){
        return jdbc.queryForObject("SELECT spot_id FROM trade_arrangements WHERE id=?",Long.class,arrangement);
    }
    public void bind(long arrangement,long spot){
        jdbc.update("UPDATE trade_arrangements SET spot_id=? WHERE id=?",spot,arrangement);
    }
    public String snapshot(long spot, LocalDateTime at, LocalDateTime end) {
        if(at==null)throw new com.neighbortrade.common.exception.ApiException(com.neighbortrade.common.api.ErrorCode.VALIDATION_ERROR);
        var local=at.plusHours(8);
        var until=(end==null?at.plusMinutes(30):end).plusHours(8);
        var rows=jdbc.queryForList("""
          SELECT CONCAT(b.name,' · ',b.location,' [',b.id,']') FROM public_spots b JOIN local_spaces s ON s.id=b.space_id
          WHERE b.id=? AND s.active AND b.active AND (b.closed_until IS NULL OR b.closed_until<=?)
          AND b.opens<=? AND b.closes>=? FOR SHARE
          """,String.class,spot,at,local.toLocalTime(),until.toLocalTime());
        if(rows.isEmpty()||!local.toLocalDate().equals(until.toLocalDate()))
            throw new com.neighbortrade.common.exception.ApiException(com.neighbortrade.common.api.ErrorCode.CONFLICT,"公共点已关闭或不在开放时间");
        return rows.get(0);
    }

    public Optional<Row> find(Long id) {
        return jdbc.query(SELECT + " WHERE id=?", this::map, id).stream().findFirst();
    }

    public List<Row> history(Long reservationId) {
        return jdbc.query(SELECT + " WHERE reservation_id=? ORDER BY version_no", this::map, reservationId);
    }

    public List<Row> lockVersions(Long reservationId) {
        return jdbc.query(SELECT + " WHERE reservation_id=? ORDER BY id FOR UPDATE", this::map, reservationId);
    }

    public LocalDateTime now() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)", LocalDateTime.class);
    }

    public void insert(Long id, Long reservationId, int version, Long actor, TradeArrangementTerms terms,
            boolean keyChange, Row consentSource, LocalDateTime now) {
        jdbc.update("""
                INSERT INTO trade_arrangements
                  (id,reservation_id,version_no,status,trade_method,handover_at,handover_location,
                   shipping_address,contact_note,important_terms,notes,is_key_change,created_by,
                   buyer_confirmed_at,seller_confirmed_at,confirmed_at,created_at,updated_at,handover_end_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, id, reservationId, version, keyChange ? "PENDING_CONFIRMATION" : "CONFIRMED",
                terms.tradeMethod(), terms.handoverAt(), terms.handoverLocation(), terms.shippingAddress(),
                terms.contactNote(), terms.importantTerms(), terms.notes(), keyChange, actor,
                keyChange ? null : consentSource.buyerConfirmedAt(),
                keyChange ? null : consentSource.sellerConfirmedAt(), keyChange ? null : now, now, now, terms.handoverEndAt());
    }

    public void lockScheduleParticipants(long buyer,long seller) {
        for (long user : new long[]{Math.min(buyer,seller),Math.max(buyer,seller)}) {
            jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, user);
        }
    }

    public boolean hasScheduleConflict(long reservation, long buyer, long seller, LocalDateTime start, LocalDateTime end) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM trade_arrangements a JOIN reservations r ON r.id=a.reservation_id
                WHERE a.reservation_id<>? AND a.status='CONFIRMED' AND a.trade_method='IN_PERSON'
                  AND r.status IN ('ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW')
                  AND (r.buyer_id IN (?,?) OR r.seller_id IN (?,?))
                  AND a.handover_at<? AND COALESCE(a.handover_end_at,DATE_ADD(a.handover_at, INTERVAL 30 MINUTE))>?)
                """, Boolean.class, reservation, buyer, seller, buyer, seller, end, start));
    }

    public void confirmParty(Long id, boolean buyer, LocalDateTime now) {
        String column = buyer ? "buyer_confirmed_at" : "seller_confirmed_at";
        requireOne(jdbc.update("UPDATE trade_arrangements SET " + column + "=?,updated_at=?"
                + " WHERE id=? AND status='PENDING_CONFIRMATION' AND " + column + " IS NULL", now, now, id));
    }

    public void supersede(Long id, LocalDateTime now) {
        requireOne(jdbc.update("""
                UPDATE trade_arrangements SET status='SUPERSEDED',superseded_at=?,updated_at=?
                WHERE id=? AND status='CONFIRMED'
                """, now, now, id));
    }

    public void activate(Long id, LocalDateTime now) {
        requireOne(jdbc.update("""
                UPDATE trade_arrangements SET status='CONFIRMED',confirmed_at=?,updated_at=?
                WHERE id=? AND status='PENDING_CONFIRMATION'
                AND buyer_confirmed_at IS NOT NULL AND seller_confirmed_at IS NOT NULL
                """, now, now, id));
    }

    public void reject(Long id, String reason, LocalDateTime now) {
        requireOne(jdbc.update("""
                UPDATE trade_arrangements SET status='REJECTED',rejection_reason=?,updated_at=?
                WHERE id=? AND status='PENDING_CONFIRMATION'
                """, reason, now, id));
    }

    public void audit(Long id, Long actor, Long arrangementId, String action, String summary) {
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary)
                VALUES (?,'USER',?,?,'TRADE_ARRANGEMENT',?,?)
                """, id, actor, action, arrangementId, summary);
    }

    private Row map(ResultSet rs, int index) throws SQLException {
        return new Row(rs.getLong("id"), rs.getLong("reservation_id"), rs.getInt("version_no"), rs.getString("status"),
                new TradeArrangementTerms(rs.getString("trade_method"), rs.getObject("handover_at", LocalDateTime.class),
                        rs.getString("handover_location"), rs.getString("shipping_address"), rs.getString("contact_note"),
                        rs.getString("important_terms"), rs.getString("notes"), rs.getObject("handover_end_at", LocalDateTime.class)),
                rs.getBoolean("is_key_change"), rs.getLong("created_by"),
                rs.getObject("buyer_confirmed_at", LocalDateTime.class), rs.getObject("seller_confirmed_at", LocalDateTime.class),
                rs.getObject("confirmed_at", LocalDateTime.class), rs.getObject("superseded_at", LocalDateTime.class),
                rs.getString("rejection_reason"), rs.getObject("created_at", LocalDateTime.class), rs.getObject("updated_at", LocalDateTime.class));
    }

    private static void requireOne(int affected) {
        if (affected != 1) throw new IllegalStateException("Trade arrangement state changed unexpectedly");
    }

    public record Row(Long id, Long reservationId, int versionNo, String status, TradeArrangementTerms terms,
                      boolean keyChange, Long createdBy, LocalDateTime buyerConfirmedAt, LocalDateTime sellerConfirmedAt,
                      LocalDateTime confirmedAt, LocalDateTime supersededAt, String rejectionReason,
                      LocalDateTime createdAt, LocalDateTime updatedAt) { }
}
