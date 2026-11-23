package com.neighbortrade.module.admin.repository;

import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.admin.dto.CancellationReviewResponse.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Repository
public class CancellationReviewRepository {
    private final JdbcTemplate jdbc;
    public CancellationReviewRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    private static final String FROM="""
            FROM cancellation_requests c JOIN reservations r ON r.id=c.reservation_id
            JOIN products p ON p.id=r.product_id
            JOIN users b ON b.id=r.buyer_id JOIN users s ON s.id=r.seller_id
            JOIN users u ON u.id=c.requested_by
            LEFT JOIN case_deadlines d ON d.case_type='CANCELLATION_REQUEST' AND d.case_id=c.id
                AND d.deadline_type='CANCELLATION_CONFIRMATION'
            WHERE c.status='PENDING' AND c.escalated_at IS NOT NULL AND r.status='PLATFORM_REVIEW'
            """;
    private static final String SELECT="""
            SELECT c.id,c.reservation_id,r.product_id,p.title,b.display_name AS buyer_name,
                s.display_name AS seller_name,u.display_name AS requester_name,c.request_reason,
                d.deadline_at,c.escalated_at
            """;
    public PageResponse<Summary> page(int page,int size) {
        Long total=jdbc.queryForObject("SELECT COUNT(*) "+FROM,Long.class);
        var rows=jdbc.query(SELECT+FROM+" ORDER BY c.escalated_at,c.id LIMIT ? OFFSET ?",this::summary,size,(long)page*size);
        return PageResponse.of(rows,page,size,total==null?0:total);
    }
    public Optional<Summary> find(Long id) {
        return jdbc.query(SELECT+FROM+" AND c.id=?",this::summary,id).stream().findFirst();
    }
    public List<Notice> notices(Long request) {
        return jdbc.query("""
                SELECT n.id,n.notification_type,n.delivery_status,n.sent_at,a.attempt_no,a.error_code
                FROM notifications n LEFT JOIN notification_delivery_attempts a ON a.notification_id=n.id
                    AND a.attempt_no=(SELECT MAX(x.attempt_no) FROM notification_delivery_attempts x WHERE x.notification_id=n.id)
                WHERE n.business_type='CANCELLATION_REQUEST' AND n.business_id=?
                ORDER BY n.created_at,n.id
                """,(r,n)->new Notice(r.getLong("id"),r.getString("notification_type"),r.getString("delivery_status"),
                        instant(r,"sent_at"),r.getObject("attempt_no",Integer.class),r.getString("error_code")),request);
    }
    public List<Task> tasks(Long request) {
        return jdbc.query("""
                SELECT t.id,t.business_id,t.status,t.attempt_count,t.max_attempts,t.idempotency_key
                FROM scheduled_tasks t JOIN notifications n ON n.id=t.business_id
                WHERE t.business_type='NOTIFICATION' AND t.task_type='SEND_NOTIFICATION'
                    AND n.business_type='CANCELLATION_REQUEST' AND n.business_id=? ORDER BY t.id
                """,(r,n)->new Task(r.getLong("id"),r.getLong("business_id"),r.getString("status"),
                        r.getInt("attempt_count"),r.getInt("max_attempts"),r.getString("idempotency_key")),request);
    }
    private Summary summary(ResultSet r,int n) throws SQLException {
        return new Summary(r.getLong("id"),r.getLong("reservation_id"),r.getLong("product_id"),r.getString("title"),
                r.getString("buyer_name"),r.getString("seller_name"),r.getString("requester_name"),r.getString("request_reason"),
                instant(r,"deadline_at"),instant(r,"escalated_at"));
    }
    private static Instant instant(ResultSet r,String field) throws SQLException {
        LocalDateTime value=r.getObject(field,LocalDateTime.class);return value==null?null:value.toInstant(ZoneOffset.UTC);
    }
}
