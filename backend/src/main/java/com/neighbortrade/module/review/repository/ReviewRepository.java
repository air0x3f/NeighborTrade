package com.neighbortrade.module.review.repository;

import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.review.dto.ReviewSummaryResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ReviewRepository {
    public static final String VISIBLE=" AND NOT EXISTS(SELECT 1 FROM review_windows w WHERE w.reservation_id=r.reservation_id AND w.unlocked_at IS NULL)";
    // The DDL cannot express these cross-table invariants; do not publish corrupt/imported ratings.
    public static final String SCORED = """
            FROM reviews r JOIN reservations rv ON rv.id=r.reservation_id AND rv.status='COMPLETED' AND r.created_at>=rv.closed_at
              AND ((r.reviewer_id=rv.buyer_id AND r.reviewee_id=rv.seller_id)
                OR (r.reviewer_id=rv.seller_id AND r.reviewee_id=rv.buyer_id))
            JOIN products p ON p.id=rv.product_id AND p.listing_status='SOLD'
            """;
    public static final String VALID_JOIN=SCORED+" AND NOT EXISTS(SELECT 1 FROM review_details d WHERE d.review_id=r.id AND d.hidden_at IS NOT NULL)";
    private static final String COLUMNS = "SELECT r.id,r.reservation_id,r.reviewer_id,r.reviewee_id,r.rating,r.content,r.created_at ";
    private final JdbcTemplate jdbc;
    public ReviewRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<Row> findByReviewer(Long reservation, Long reviewer) {
        return jdbc.query("SELECT id,reservation_id,reviewer_id,reviewee_id,rating,content,created_at FROM reviews WHERE reservation_id=? AND reviewer_id=?",
                this::map, reservation, reviewer).stream().findFirst();
    }

    public void insert(Long id, Long reservation, Long reviewer, Long reviewee, int rating, String content) {
        jdbc.update("""
                INSERT INTO reviews(id,reservation_id,reviewer_id,reviewee_id,rating,content,created_at,updated_at)
                VALUES (?,?,?,?,?,?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """, id, reservation, reviewer, reviewee, rating, content);
    }

    public List<Row> forReservation(Long reservation) {
        return jdbc.query(COLUMNS + VALID_JOIN + " WHERE r.reservation_id=? ORDER BY r.created_at,r.id", this::map, reservation);
    }

    public PageResponse<Row> mine(Long userId, boolean received, int page, int size) {
        String where = received ? " WHERE r.reviewee_id=?"+VISIBLE : " WHERE r.reviewer_id=?";
        Long total = jdbc.queryForObject("SELECT COUNT(*) " + VALID_JOIN + where, Long.class, userId);
        List<Row> rows = jdbc.query(COLUMNS + VALID_JOIN + where + " ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",
                this::map, userId, size, (long) page * size);
        return PageResponse.of(rows, page, size, total == null ? 0 : total);
    }

    public Optional<ReviewSummaryResponse> summary(Long userId) {
        return jdbc.query("""
                SELECT u.id,COUNT(p.id) AS total_count,
                       ROUND(AVG(CASE WHEN p.id IS NOT NULL THEN r.rating END),2) AS average_rating,
                       COALESCE(SUM(CASE WHEN p.id IS NOT NULL AND r.rating=1 THEN 1 ELSE 0 END),0) AS star1,
                       COALESCE(SUM(CASE WHEN p.id IS NOT NULL AND r.rating=2 THEN 1 ELSE 0 END),0) AS star2,
                       COALESCE(SUM(CASE WHEN p.id IS NOT NULL AND r.rating=3 THEN 1 ELSE 0 END),0) AS star3,
                       COALESCE(SUM(CASE WHEN p.id IS NOT NULL AND r.rating=4 THEN 1 ELSE 0 END),0) AS star4,
                       COALESCE(SUM(CASE WHEN p.id IS NOT NULL AND r.rating=5 THEN 1 ELSE 0 END),0) AS star5
                FROM users u LEFT JOIN reviews r ON r.reviewee_id=u.id AND NOT EXISTS(SELECT 1 FROM review_windows w WHERE w.reservation_id=r.reservation_id AND w.unlocked_at IS NULL)
                LEFT JOIN reservations rv ON rv.id=r.reservation_id AND rv.status='COMPLETED' AND r.created_at>=rv.closed_at
                  AND ((r.reviewer_id=rv.buyer_id AND r.reviewee_id=rv.seller_id)
                    OR (r.reviewer_id=rv.seller_id AND r.reviewee_id=rv.buyer_id))
                LEFT JOIN products p ON p.id=rv.product_id AND p.listing_status='SOLD'
                WHERE u.id=? AND u.status='ACTIVE' GROUP BY u.id
                """, (rs,n) -> new ReviewSummaryResponse(rs.getLong("id"), rs.getLong("total_count"), rs.getBigDecimal("average_rating"),
                rs.getLong("star1"), rs.getLong("star2"), rs.getLong("star3"), rs.getLong("star4"), rs.getLong("star5")), userId).stream().findFirst();
    }

    public void audit(Long id, Long actor, Long reviewId) {
        jdbc.update("""
                INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary,created_at)
                VALUES (?,'USER',?,'REVIEW_CREATED','REVIEW',?,'Completed transaction review created',UTC_TIMESTAMP(3))
                """, id, actor, reviewId);
    }

    private Row map(ResultSet rs, int index) throws SQLException {
        return new Row(rs.getLong("id"), rs.getLong("reservation_id"), rs.getLong("reviewer_id"), rs.getLong("reviewee_id"),
                rs.getInt("rating"), rs.getString("content"), rs.getObject("created_at", LocalDateTime.class));
    }
    public record Row(Long id, Long reservationId, Long reviewerId, Long revieweeId, int rating, String content, LocalDateTime createdAt) { }
}
