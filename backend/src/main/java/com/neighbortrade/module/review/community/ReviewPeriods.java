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

import com.neighbortrade.common.contract.ReviewPeriodPort;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.service.*;
import com.neighbortrade.module.review.dto.CreateReviewRequest;
import com.neighbortrade.module.product.engagement.Community;
import org.springframework.beans.factory.annotation.Value;

@Service
@Transactional(propagation=Propagation.MANDATORY)
public class ReviewPeriods implements ReviewPeriodPort,BusinessTaskHandler {
    private final JdbcTemplate db;
    private final ScheduledTaskRepository tasks;
    private final NotificationOutboxService notices;
    private final SnowflakeIdGenerator ids;
    private final int days;
    static final Set<String> POSITIVE=Set.of("ACCURATE","FAST","FRIENDLY","PUNCTUAL","PACKED","CLEAN","SMOOTH","TRUST","SWAP");
    private static final Set<String> NEGATIVE=Set.of("SLOW","DELAY","DETAIL");
    public ReviewPeriods(JdbcTemplate db,ScheduledTaskRepository tasks,NotificationOutboxService notices,
            SnowflakeIdGenerator ids,@Value("${neighbortrade.review.days:15}") int days){
        this.db=db;this.tasks=tasks;this.notices=notices;this.ids=ids;
        if(days<1||days>365)throw new IllegalArgumentException("Invalid review period");
        this.days=days;
    }
    public void open(long id){
        if(db.update("""
            INSERT INTO review_windows(reservation_id,due_at)
            SELECT id,TIMESTAMPADD(DAY,?,closed_at) FROM reservations WHERE id=? AND status='COMPLETED'
            """,days,id)!=1)throw new IllegalStateException("Missing completed reservation");
        var due=db.queryForObject("SELECT due_at FROM review_windows WHERE reservation_id=?",LocalDateTime.class,id);
        tasks.insert(ids.nextId(),"REVIEW_UNLOCK","REVIEW",id,due,"unlock:"+id);
    }
    @Transactional(propagation=Propagation.SUPPORTS)
    public boolean supports(String type){return "REVIEW_UNLOCK".equals(type);}
    public boolean visible(long id){
        return db.queryForObject("SELECT COUNT(*) FROM review_windows WHERE reservation_id=? AND unlocked_at IS NULL",Integer.class,id)==0;
    }
    private boolean lock(long id){
        return !db.queryForList("SELECT reservation_id FROM review_windows WHERE reservation_id=? FOR UPDATE",Long.class,id).isEmpty();
    }
    private static void valid(boolean ok){if(!ok)throw new ApiException(ErrorCode.VALIDATION_ERROR);}
    private static String codes(CreateReviewRequest q){
        if(q.tags()==null)return "";
        var tags=new TreeSet<String>();
        for(String tag:q.tags())valid(tag!=null&&(POSITIVE.contains(tag)||NEGATIVE.contains(tag))&&tags.add(tag));
        valid(tags.size()<=5);return String.join(",",tags);
    }
    private static boolean anonymous(CreateReviewRequest q){return !Boolean.FALSE.equals(q.anonymous());}
    private static boolean publish(CreateReviewRequest q){return Boolean.TRUE.equals(q.publicBody());}
    private boolean legacy(CreateReviewRequest q){
        return q.accuracy()==null&&q.conditionMatch()==null&&q.communication()==null&&q.punctuality()==null
            &&q.fulfillment()==null&&codes(q).isEmpty()&&!publish(q);
    }
    public boolean before(long id,long author,CreateReviewRequest q){
        if(!lock(id)){valid(legacy(q));return false;}
        if(db.queryForObject("""
            SELECT COUNT(*) FROM review_windows WHERE reservation_id=? AND unlocked_at IS NULL AND due_at>UTC_TIMESTAMP(3)
            """,Integer.class,id)!=1)throw new ApiException(ErrorCode.REVIEW_NOT_ALLOWED);
        boolean swap=db.queryForObject("SELECT COUNT(*) FROM exchange_proposals WHERE first_reservation_id=?",Integer.class,id)>0;
        boolean buyer=db.queryForObject("SELECT buyer_id FROM reservations WHERE id=?",Long.class,id)==author;
        boolean mail=db.queryForObject("SELECT COUNT(*) FROM trade_arrangements WHERE reservation_id=? AND status='CONFIRMED' AND trade_method='MAIL'",Integer.class,id)>0;
        for(Integer score:Arrays.asList(q.accuracy(),q.conditionMatch(),q.communication(),q.punctuality(),q.fulfillment()))
            valid(score==null||score>=1&&score<=5);
        valid((swap||buyer)?q.fulfillment()==null:q.accuracy()==null&&q.conditionMatch()==null);
        String tags=codes(q);
        valid(!mail||q.punctuality()==null&&!tags.contains("PUNCTUAL")&&!tags.contains("DELAY"));
        valid(swap||!tags.contains("SWAP"));
        if(publish(q))Community.safe(q.content());
        return true;
    }
    public void retry(long review,CreateReviewRequest q){
        var same=db.query("""
            SELECT accuracy<=>? AND condition_match<=>? AND communication<=>? AND punctuality<=>? AND fulfillment<=>?
              AND tags=? AND anonymous=? AND public_body=? FROM review_details WHERE review_id=?
            """,(rs,n)->rs.getBoolean(1),q.accuracy(),q.conditionMatch(),q.communication(),q.punctuality(),q.fulfillment(),
                codes(q),anonymous(q),publish(q),review);
        if(same.isEmpty()?!legacy(q):!same.get(0))throw new ApiException(ErrorCode.REVIEW_ALREADY_EXISTS);
    }
    public void record(long reservation,long review,CreateReviewRequest q){
        db.update("""
            INSERT INTO review_details(review_id,accuracy,condition_match,communication,punctuality,fulfillment,tags,anonymous,public_body)
            VALUES(?,?,?,?,?,?,?,?,?)
            """,review,q.accuracy(),q.conditionMatch(),q.communication(),q.punctuality(),q.fulfillment(),codes(q),anonymous(q),publish(q));
        if(db.queryForObject("SELECT COUNT(*) FROM reviews WHERE reservation_id=?",Integer.class,reservation)==2)unlock(reservation,false);
    }
    private void unlock(long id,boolean expired){
        if(db.update("UPDATE review_windows SET unlocked_at="+(expired?"due_at":"UTC_TIMESTAMP(3)")+
                " WHERE reservation_id=? AND unlocked_at IS NULL"+(expired?" AND due_at<=UTC_TIMESTAMP(3)":""),id)==0)return;
        for(long user:db.queryForList("SELECT reviewee_id FROM reviews WHERE reservation_id=?",Long.class,id))
            notices.publishBusiness("RESERVATION",id,user,"REVIEW_UNLOCKED","交易评价已解锁","可以查看收到的评价。","revealed:"+id+":"+user);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void execute(ClaimedTask claim){
        long id=claim.businessId();
        if(!lock(id))return;
        if(db.queryForObject("SELECT COUNT(*) FROM review_windows WHERE reservation_id=? AND unlocked_at IS NULL AND due_at>UTC_TIMESTAMP(3)",Integer.class,id)>0)
            throw new IllegalStateException("Review task is not due");
        var task=tasks.lockById(claim.id()).orElseThrow();
        if(!tasks.ownsLease(task,claim))throw new NotificationDeliverySupport.StaleLease();
        if(!"REVIEW".equals(task.businessType())||!Objects.equals(task.businessId(),id)||!supports(task.taskType())
                ||!("unlock:"+id).equals(task.idempotencyKey()))throw new IllegalStateException("Invalid unlock task");
        unlock(id,true);
    }
}
