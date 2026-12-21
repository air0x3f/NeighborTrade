package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.repository.NotificationRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.service.BusinessNotificationDelivery;
import com.neighbortrade.module.notification.service.BusinessTaskHandler;
import com.neighbortrade.module.notification.service.NotificationDeliverySupport;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

@Service
public class ProductPriceAlerts implements BusinessTaskHandler, BusinessNotificationDelivery {
    private static final String TASK="PRODUCT_PRICE_DROP";
    private static final int BATCH=50;
    private final JdbcTemplate db;
    private final SnowflakeIdGenerator ids;
    private final ScheduledTaskRepository tasks;
    private final NotificationOutboxService outbox;
    private final NotificationRepository notifications;
    private final NotificationDeliverySupport delivery;
    private final EngagementRepository products;

    public ProductPriceAlerts(JdbcTemplate db, SnowflakeIdGenerator ids, ScheduledTaskRepository tasks,
                              NotificationOutboxService outbox, NotificationRepository notifications,
                              NotificationDeliverySupport delivery, EngagementRepository products) {
        this.db=db;
        this.ids=ids;
        this.tasks=tasks;
        this.outbox=outbox;
        this.notifications=notifications;
        this.delivery=delivery;
        this.products=products;
    }

    private record Change(long id, BigDecimal previous, BigDecimal price, String intent, LocalDateTime time, long cursor) {}

    private Change latest(long product) {
        return db.query("""
                SELECT id,old_price,new_price,intent_type,effective_at,processed_user_id
                FROM product_price_events WHERE product_id=? ORDER BY id DESC LIMIT 1
                """,(r,n)->new Change(r.getLong(1),r.getBigDecimal(2),r.getBigDecimal(3),r.getString(4),
                r.getObject(5,LocalDateTime.class),r.getLong(6)),product).stream().findFirst().orElse(null);
    }

    // Runs under the listing transaction's product lock. Fan-out is always asynchronous.
    @Transactional(propagation=Propagation.MANDATORY)
    public void listed(long product) {
        var previous=latest(product);
        long event=ids.nextId();
        db.update("""
                INSERT INTO product_price_events(id,product_id,old_price,new_price,intent_type,effective_at)
                SELECT ?,id,?,price,intent_type,published_at FROM products WHERE id=? AND listing_status='LISTED'
                """,event,previous==null?null:previous.price(),product);
        var current=latest(product);
        if (previous!=null && "SALE".equals(previous.intent()) && "SALE".equals(current.intent())
                && current.price().compareTo(previous.price())<0) enqueue(product,event,0);
    }

    private void enqueue(long product,long event,long cursor) {
        tasks.insert(ids.nextId(),TASK,businessType(),product,LocalDateTime.now(ZoneOffset.UTC),
                "price-drop:"+event+":"+cursor);
    }

    @Override public boolean supports(String type) { return TASK.equals(type); }
    @Override public String businessType() { return "PRODUCT"; }

    private boolean visible(long product) {
        return !products.counters(0,java.util.List.of(product)).isEmpty();
    }

    @Override
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void execute(ClaimedTask claim) {
        long product=claim.businessId();
        products.lock(product);
        var change=latest(product);
        var task=tasks.findById(claim.id()).orElseThrow();
        if (!TASK.equals(task.taskType()) || !businessType().equals(task.businessType())
                || !Objects.equals(task.businessId(),product)) throw new IllegalStateException("Invalid price task");
        if (change==null || !task.idempotencyKey().equals("price-drop:"+change.id()+":"+change.cursor())
                || !visible(product)) return;
        var recipients=db.queryForList("""
                SELECT f.user_id FROM product_favorites f JOIN users u ON u.id=f.user_id
                JOIN products p ON p.id=f.product_id
                WHERE f.product_id=? AND f.user_id>? AND (NOT p.members_only OR EXISTS(SELECT 1 FROM space_members sm JOIN local_spaces ls ON ls.id=sm.space_id AND ls.active WHERE sm.space_id=p.space_id AND sm.state='JOINED' AND sm.user_id=u.id)) AND f.alert_since IS NOT NULL AND f.alert_since<=?
                AND f.user_id<>p.seller_id AND u.status='ACTIVE'
                AND (f.last_alert_at IS NULL OR f.last_alert_at<=UTC_TIMESTAMP(3)-INTERVAL 24 HOUR)
                ORDER BY f.user_id LIMIT ? FOR UPDATE
                """,Long.class,product,change.cursor(),change.time(),BATCH);
        String title=db.queryForObject("SELECT title FROM products WHERE id=?",String.class,product);
        String body="《"+title+"》从 ¥"+change.previous()+" 降至 ¥"+change.price()+"，降价 ¥"
                +change.previous().subtract(change.price())+"。生效时间 "+change.time().toInstant(ZoneOffset.UTC)
                +"，点击查看商品。";
        for (long uid:recipients) {
            long notice=outbox.publishBusiness("PRODUCT",product,uid,TASK,"收藏的商品降价了",body,
                    "price:"+change.id()+":"+uid);
            db.update("UPDATE product_favorites SET pending_notice=? WHERE user_id=? AND product_id=?",notice,uid,product);
        }
        if (!recipients.isEmpty()) {
            long cursor=recipients.get(recipients.size()-1);
            db.update("UPDATE product_price_events SET processed_user_id=? WHERE id=?",cursor,change.id());
            if (recipients.size()==BATCH) enqueue(product,change.id(),cursor);
        }
        if (!tasks.ownsLease(tasks.lockById(claim.id()).orElseThrow(),claim))
            throw new NotificationDeliverySupport.StaleLease();
    }

    @Override
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void deliver(ClaimedTask claim) {
        var head=notifications.findById(claim.businessId()).orElseThrow();
        long product=head.businessId();
        products.lock(product);
        var change=latest(product);
        boolean valid=change!=null && visible(product)
                && ("price:"+change.id()+":"+head.recipientId()).equals(head.dedupeKey())
                && !db.queryForList("""
                   SELECT f.user_id FROM product_favorites f JOIN users u ON u.id=f.user_id
                   WHERE f.product_id=? AND f.user_id=? AND f.alert_since IS NOT NULL
                   AND f.pending_notice=? AND u.status='ACTIVE' FOR UPDATE
                   """,Long.class,product,head.recipientId(),head.id()).isEmpty();
        var row=delivery.lock(head.id());
        if (!Objects.equals(row.businessId(),product) || !businessType().equals(row.businessType())
                || !Objects.equals(row.recipientId(),head.recipientId()) || !Objects.equals(row.dedupeKey(),head.dedupeKey()))
            throw new NotificationDeliverySupport.InvariantFailure("Price association changed");
        if (TASK.equals(row.notificationType()) && "PENDING".equals(row.deliveryStatus())) {
            if (!valid) {
                delivery.suppressClaim(claim,row,"SUPPRESSED_PRICE_CHANGED");
                return;
            }
            db.update("UPDATE product_favorites SET last_alert_at=UTC_TIMESTAMP(3),pending_notice=NULL WHERE product_id=? AND user_id=?",
                    product,row.recipientId());
        }
        delivery.complete(claim,delivery.deliver(row));
    }
}
