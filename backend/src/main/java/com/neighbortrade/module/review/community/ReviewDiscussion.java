package com.neighbortrade.module.review.community;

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

import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.product.engagement.Community;
import com.neighbortrade.module.user.service.AccountAccessService;
import static com.neighbortrade.module.review.repository.ReviewRepository.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ReviewDiscussion {
    private final JdbcTemplate db;
    private final NotificationOutboxService notices;
    private final SnowflakeIdGenerator ids;
    private final AccountAccessService access;
    public ReviewDiscussion(JdbcTemplate db,NotificationOutboxService notices,SnowflakeIdGenerator ids,AccountAccessService access){
        this.db=db;this.notices=notices;this.ids=ids;this.access=access;
    }
    private void lock(long id,String body,int max){
        if(body==null||body.isBlank()||body.length()>max)throw new ApiException(ErrorCode.VALIDATION_ERROR);
        Community.safe(body);
        if(db.queryForList("SELECT id FROM reviews WHERE id=? FOR UPDATE",Long.class,id).isEmpty())
            throw new ApiException(ErrorCode.NOT_FOUND);
    }
    private void audit(long actor,long id,String action,boolean admin){
        db.update("""
            INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary)
            VALUES (?,?,?,?,'REVIEW',?,?)
            """,ids.nextId(),admin?"ADMIN":"USER",actor,action,id,action);
    }
    public void hide(long actor,long id,String reason){
        lock(id,reason,300);
        if(db.update("""
            UPDATE review_details d JOIN reviews r ON r.id=d.review_id
            JOIN review_windows w ON w.reservation_id=r.reservation_id
            SET d.hidden_at=UTC_TIMESTAMP(3),d.moderator_id=?,d.reason=?
            WHERE d.review_id=? AND d.public_body AND d.hidden_at IS NULL AND w.unlocked_at IS NOT NULL
              AND r.reviewee_id<>? AND r.reviewer_id<>?
            """,actor,reason.strip(),id,actor,actor)!=1)throw new ApiException(ErrorCode.CONFLICT);
        audit(actor,id,"REVIEW_HIDDEN",true);
    }
    public void post(AuthenticatedUser actor,long id,boolean reply,String text){
        access.requireCapability(actor,"COMMUNICATION");
        lock(id,text,500);
        String kind=reply?"REPLY":"ADDENDUM";
        String where=reply?" AND r.reviewee_id=?":" AND r.reviewer_id=? AND EXISTS(SELECT 1 FROM review_windows w WHERE w.reservation_id=r.reservation_id AND w.unlocked_at+INTERVAL 30 DAY>UTC_TIMESTAMP(3))";
        long target=db.queryForList("SELECT "+(reply?"r.reviewer_id":"r.reviewee_id")+" "+VALID_JOIN+
            " WHERE r.id=? "+VISIBLE+where,Long.class,id,actor.id()).stream().findFirst()
            .orElseThrow(()->new ApiException(ErrorCode.REVIEW_NOT_ALLOWED));
        if(!access.access(target).canCommunicate())throw new ApiException(ErrorCode.REVIEW_NOT_ALLOWED);
        if(db.queryForObject("SELECT COUNT(*) FROM review_messages WHERE review_id=? AND kind=?",Integer.class,id,kind)>0)
            throw new ApiException(ErrorCode.CONFLICT);
        db.update("INSERT INTO review_messages(review_id,kind,author_id,body) VALUES(?,?,?,?)",id,kind,actor.id(),text.strip());
        audit(actor.id(),id,"REVIEW_"+kind,false);
        notices.publishBusiness("REVIEW",id,target,"REVIEW_"+kind,reply?"评价有新回复":"收到追加评价",
            "请到评价中心查看。","discussion:"+id+":"+kind);
    }
}
