package com.neighbortrade.module.notification.repository;

import com.neighbortrade.common.api.PageResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class NotificationRepository {

    private final JdbcTemplate jdbcTemplate;

    public NotificationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean allowsSocial(long id,String type) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM community_profiles WHERE user_id=? AND IF(?='NEW_FOLLOWER',notify_fans,notify_items)=0",Integer.class,id,type)==0;
    }

    public long insertPending(Long id,
                              Long recipientId,
                              String businessType,
                              Long businessId,
                              String notificationType,
                              String title,
                              String content,
                              String dedupeKey) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO notifications
                        (id, recipient_id, business_type, business_id, notification_type,
                         title, content, delivery_status, dedupe_key)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)
                    """, id, recipientId, businessType, businessId, notificationType,
                    title, content, dedupeKey);
            return id;
        } catch (DuplicateKeyException ex) {
            Long existing = jdbcTemplate.queryForObject(
                    "SELECT id FROM notifications WHERE dedupe_key = ?", Long.class, dedupeKey);
            NotificationRow row=existing==null?null:findById(existing).orElse(null);
            if (row==null || !java.util.Objects.equals(row.businessType(),businessType)
                    || !java.util.Objects.equals(row.businessId(),businessId)
                    || !java.util.Objects.equals(row.recipientId(),recipientId)
                    || !java.util.Objects.equals(row.notificationType(),notificationType)) {
                throw new IllegalStateException("Notification dedupe association mismatch",ex);
            }
            return existing;
        }
    }

    public Optional<NotificationRow> lockById(Long notificationId) {
        jdbcTemplate.queryForList("SELECT id FROM notifications WHERE id = ? FOR UPDATE", notificationId);
        return findById(notificationId);
    }

    public boolean markFailed(Long notificationId) {
        return jdbcTemplate.update("UPDATE notifications SET delivery_status='FAILED', updated_at=UTC_TIMESTAMP(3) WHERE id=? AND delivery_status='PENDING'", notificationId) == 1;
    }

    public long unreadCount(Long recipient) {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND delivery_status='SENT' AND read_at IS NULL", Long.class, recipient);
        return count == null ? 0 : count;
    }

    public void markRead(Long id, Long recipient) {
        jdbcTemplate.update("""
                UPDATE notifications SET read_at=COALESCE(read_at,UTC_TIMESTAMP(3)),updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND recipient_id=? AND delivery_status='SENT'
                """, id, recipient);
    }

    public List<Long> pendingCancellationNotices(Long requestId) {
        return jdbcTemplate.queryForList("""
                SELECT id FROM notifications WHERE business_type='CANCELLATION_REQUEST'
                AND business_id=? AND notification_type IN
                ('CANCELLATION_REQUESTED','CANCELLATION_REMINDER_24H','CANCELLATION_REMINDER_40H')
                ORDER BY id
                """, Long.class, requestId);
    }

    public Optional<NotificationRow> findById(Long notificationId) {
        List<NotificationRow> rows = jdbcTemplate.query("""
                SELECT id, recipient_id, business_type, business_id, notification_type,
                       title, content, delivery_status, sent_at, read_at, dedupe_key,
                       created_at
                FROM notifications WHERE id = ?
                """, (rs, rowNum) -> new NotificationRow(
                rs.getLong("id"),
                rs.getLong("recipient_id"),
                rs.getString("business_type"),
                rs.getObject("business_id", Long.class),
                rs.getString("notification_type"),
                rs.getString("title"),
                rs.getString("content"),
                rs.getString("delivery_status"),
                rs.getObject("sent_at", LocalDateTime.class),
                rs.getObject("read_at", LocalDateTime.class),
                rs.getString("dedupe_key"),
                rs.getObject("created_at", LocalDateTime.class)), notificationId);
        return rows.stream().findFirst();
    }

    public boolean markSent(Long notificationId) {
        return jdbcTemplate.update("""
                UPDATE notifications
                SET delivery_status = 'SENT',
                    sent_at = UTC_TIMESTAMP(3),
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ? AND delivery_status = 'PENDING'
                """, notificationId) == 1;
    }

    public void insertAttempt(Long id,
                              Long notificationId,
                              int attemptNo,
                              String status,
                              String errorCode,
                              String errorMessage) {
        jdbcTemplate.update("""
                INSERT INTO notification_delivery_attempts
                    (id, notification_id, attempt_no, channel, status,
                     error_code, error_message)
                VALUES (?, ?, ?, 'IN_APP', ?, ?, ?)
                """, id, notificationId, attemptNo, status, errorCode, errorMessage);
    }

    public PageResponse<NotificationRow> findMyPage(Long recipientId,
                                                   String status,
                                                   int page,
                                                   int size) {
        return findMyPage(recipientId,status,page,size,null);
    }
    public record NoticeChange(long recipient){}
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher events;
    public void changed(Long user){if(events!=null)events.publishEvent(new NoticeChange(user));}
    public static final String GROUP_SQL="""
        CASE WHEN business_type IN ('NEGOTIATION','DEMAND') THEN 'offer' WHEN notification_type LIKE 'REVIEW%' THEN 'review'
        WHEN notification_type='PRODUCT_PRICE_DROP' THEN 'price'
        WHEN notification_type IN ('NEW_FOLLOWER','FOLLOWED_PRODUCT') THEN 'social'
        WHEN business_type IN ('RESERVATION','EXCHANGE','TRADE_ARRANGEMENT','CANCELLATION_REQUEST') THEN 'trade'
        ELSE 'system' END
        """;
    public PageResponse<NotificationRow> findMyPage(Long recipientId,String status,int page,int size,String group) {
        String where = " FROM notifications WHERE recipient_id = ?"
                + " AND (notification_type <> 'PRODUCT_PRICE_DROP' OR delivery_status='SENT')";
        List<Object> args = new ArrayList<>();
        args.add(recipientId);
        if(group!=null && !group.isBlank()){where+=" AND ("+GROUP_SQL+")=?";args.add(group);}
        if (status != null && !status.isBlank()) {
            where += " AND delivery_status = ?";
            args.add(status);
        }
        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*)" + where, Long.class, args.toArray());
        long totalElements = total == null ? 0 : total;
        if (totalElements == 0) {
            return PageResponse.of(List.of(), page, size, 0);
        }
        args.add(size);
        args.add((long) page * size);
        List<NotificationRow> content = jdbcTemplate.query("""
                SELECT id, recipient_id, business_type, business_id, notification_type,
                       title, content, delivery_status, sent_at, read_at, dedupe_key,
                       created_at
                """ + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> new NotificationRow(
                        rs.getLong("id"),
                        rs.getLong("recipient_id"),
                        rs.getString("business_type"),
                        rs.getObject("business_id", Long.class),
                        rs.getString("notification_type"),
                        rs.getString("title"),
                        rs.getString("content"),
                        rs.getString("delivery_status"),
                        rs.getObject("sent_at", LocalDateTime.class),
                        rs.getObject("read_at", LocalDateTime.class),
                        rs.getString("dedupe_key"),
                        rs.getObject("created_at", LocalDateTime.class)),
                args.toArray());
        return PageResponse.of(content, page, size, totalElements);
    }

    public int nextAttemptNo(Long notificationId) {
        Integer max = jdbcTemplate.queryForObject("""
                SELECT COALESCE(MAX(attempt_no), 0)
                FROM notification_delivery_attempts
                WHERE notification_id = ?
                """, Integer.class, notificationId);
        return (max == null ? 0 : max) + 1;
    }

    public record NotificationRow(
            Long id,
            Long recipientId,
            String businessType,
            Long businessId,
            String notificationType,
            String title,
            String content,
            String deliveryStatus,
            LocalDateTime sentAt,
            LocalDateTime readAt,
            String dedupeKey,
            LocalDateTime createdAt
    ) {
    }
}
