package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;

import com.neighbortrade.module.notification.repository.*;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.service.*;

@Service
public class SocialNotices implements BusinessTaskHandler,BusinessNotificationDelivery {
    private static final String TASK="FAN_OUT";
    private static final String ELIGIBLE="""
        FROM community_publications v JOIN products p ON v.product_id=p.id
        JOIN user_follows f ON f.target_id=v.seller_id JOIN users u ON u.id=f.follower_id
        LEFT JOIN community_profiles c ON c.user_id=u.id
        WHERE v.product_id=? AND (NOT p.members_only OR EXISTS(SELECT 1 FROM space_members sm JOIN local_spaces ls ON ls.id=sm.space_id AND ls.active WHERE sm.space_id=p.space_id AND sm.state='JOINED' AND sm.user_id=u.id)) AND f.active AND f.notify_items AND f.followed_at<=v.published_at
        AND COALESCE(c.notify_items,1) AND COALESCE(c.preference,'ALL') IN ('ALL',p.intent_type)
        AND
        """+CommunityService.ACTIVE+"""
         AND NOT EXISTS(SELECT 1 FROM punishments ban WHERE ban.user_id=u.id AND ban.status='ACTIVE'
             AND ban.scope_code='COMMUNICATION' AND ban.start_at<=UTC_TIMESTAMP(3)
             AND (ban.is_permanent=1 OR ban.end_at>UTC_TIMESTAMP(3)))
        """;
    private final JdbcTemplate db;
    private final SnowflakeIdGenerator ids;
    private final ScheduledTaskRepository tasks;
    private final NotificationOutboxService outbox;
    private final NotificationRepository notifications;
    private final NotificationDeliverySupport delivery;
    private final EngagementRepository products;

    public SocialNotices(JdbcTemplate db,SnowflakeIdGenerator ids,ScheduledTaskRepository tasks,
            NotificationOutboxService outbox,NotificationRepository notifications,NotificationDeliverySupport delivery,
            EngagementRepository products){
        this.db=db;this.ids=ids;this.tasks=tasks;this.outbox=outbox;
        this.notifications=notifications;this.delivery=delivery;this.products=products;
    }
    public boolean supports(String type){return TASK.equals(type);}
    public String businessType(){return "USER";}
    private void enqueue(long product,long cursor){
        tasks.insert(ids.nextId(),TASK,businessType(),product,LocalDateTime.now(ZoneOffset.UTC),"fans:"+product+":"+cursor);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void listed(long product){
        if(db.update("""
            INSERT INTO community_publications(product_id,seller_id,published_at)
            SELECT id,seller_id,UTC_TIMESTAMP(3) FROM products WHERE id=?
            AND NOT EXISTS(SELECT 1 FROM community_publications WHERE product_id=?)
            """,product,product)==1)enqueue(product,0);
    }
    private boolean visible(long product){
        return !products.counters(0,List.of(product)).isEmpty() && !db.queryForList(
            "SELECT u.id FROM users u JOIN products p ON p.seller_id=u.id WHERE p.id=? AND "+CommunityService.ACTIVE,Long.class,product).isEmpty();
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void execute(ClaimedTask claim){
        long product=claim.businessId();
        products.lock(product);
        var task=tasks.findById(claim.id()).orElseThrow();
        long cursor=db.queryForObject("SELECT processed_user_id FROM community_publications WHERE product_id=?",Long.class,product);
        if(!TASK.equals(task.taskType())||!businessType().equals(task.businessType())||!Objects.equals(task.businessId(),product))
            throw new IllegalStateException("Invalid fan task");
        if(!("fans:"+product+":"+cursor).equals(task.idempotencyKey())||!visible(product))return;
        var targets=db.queryForList("SELECT f.follower_id "+ELIGIBLE+
            " AND f.follower_id>? ORDER BY f.follower_id LIMIT 50",Long.class,product,cursor);
        for(long user:targets)
            outbox.publishBusiness("USER",product,user,"FOLLOWED_PRODUCT","关注的卖家上新了","点击查看新发布的闲置。","first:"+product+":"+user);
        if(!targets.isEmpty()){
            long last=targets.get(targets.size()-1);
            db.update("UPDATE community_publications SET processed_user_id=? WHERE product_id=?",last,product);
            if(targets.size()==50)enqueue(product,last);
        }
        if(!tasks.ownsLease(tasks.lockById(claim.id()).orElseThrow(),claim))throw new NotificationDeliverySupport.StaleLease();
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void deliver(ClaimedTask claim){
        var head=notifications.findById(claim.businessId()).orElseThrow();
        long id=head.businessId(),user=head.recipientId();
        boolean valid=true;
        if("FOLLOWED_PRODUCT".equals(head.notificationType())){
            products.lock(id);
            valid=("first:"+id+":"+user).equals(head.dedupeKey()) && visible(id) && !db.queryForList(
                "SELECT f.follower_id "+ELIGIBLE+" AND f.follower_id=? FOR UPDATE",Long.class,id,user).isEmpty();
        }else if("NEW_FOLLOWER".equals(head.notificationType())){
            valid=!db.queryForList("""
                SELECT u.id FROM users u JOIN user_follows f ON f.follower_id=u.id
                JOIN users t ON t.id=f.target_id LEFT JOIN community_profiles c ON c.user_id=t.id
                WHERE u.id=? AND t.id=? AND f.active AND f.followed_at<=? AND COALESCE(c.notify_fans,1)
                AND t.status='ACTIVE' AND
                """+CommunityService.ACTIVE+" FOR UPDATE",Long.class,id,user,head.createdAt()).isEmpty();
        }
        var row=delivery.lock(head.id());
        if(!Objects.equals(head.businessId(),row.businessId())||!Objects.equals(head.recipientId(),row.recipientId())
                ||!businessType().equals(row.businessType())||!Objects.equals(head.notificationType(),row.notificationType())
                ||!Objects.equals(head.dedupeKey(),row.dedupeKey()))
            throw new NotificationDeliverySupport.InvariantFailure("Social association changed");
        if(!valid && "PENDING".equals(row.deliveryStatus()))delivery.suppressClaim(claim,row,"SUPPRESSED_SOCIAL_CHANGED");
        else delivery.complete(claim,delivery.deliver(row));
    }
}
