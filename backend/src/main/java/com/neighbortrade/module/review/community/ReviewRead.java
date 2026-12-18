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

import com.neighbortrade.module.product.engagement.CommunityService;
import static com.neighbortrade.module.product.engagement.Community.*;
import static com.neighbortrade.module.review.repository.ReviewRepository.*;
import static com.neighbortrade.module.review.community.PublicCredit.*;
import java.sql.*;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class ReviewRead {
    private final JdbcTemplate db;
    private final CommunityService people;
    public ReviewRead(JdbcTemplate db,CommunityService people){this.db=db;this.people=people;}
    public record Text(String body,Instant createdAt){}
    public record ReviewDetail(int rating,String content,Instant createdAt,Integer accuracy,Integer conditionMatch,
                         Integer communication,Integer punctuality,Integer fulfillment,List<String> tags,
                         Text reply,Text addendum){}
    public record Published(Long authorId,String tradeType,String role,ReviewDetail detail){}
    public record Moderation(long reviewId,long revieweeId,ReviewDetail detail){}
    public record PrivateReview(long id,boolean anonymous,boolean publicBody,boolean hidden,boolean canReply,
            boolean canAdd,ReviewDetail detail){}
    public record Trade(long reservationId,long partnerId,String title,String tradeType,boolean buyer,boolean mail,
            Instant dueAt,Instant unlockedAt,boolean canWrite,boolean waiting,PrivateReview sent,PrivateReview received){}
    private static String cols(String a){
        return (a+".id,"+a+".rating,"+a+".content,"+a+".created_at,d.accuracy,d.condition_match,d.communication,d.punctuality,d.fulfillment,d.tags,"
            +"d.anonymous,d.public_body,d.hidden_at,l.body reply,l.created_at replied_at,h.body addition,h.created_at added_at");
    }
    private static String messages(String a){
        return " LEFT JOIN review_details d ON d.review_id="+a+".id LEFT JOIN review_messages l ON l.review_id="+a+
            ".id AND l.kind='REPLY' LEFT JOIN review_messages h ON h.review_id="+a+".id AND h.kind='ADDENDUM' ";
    }
    private ReviewDetail detail(ResultSet s)throws SQLException{
        String tags=s.getString("tags");
        return new ReviewDetail(s.getInt("rating"),s.getString("content"),instant(s,"created_at"),
            s.getObject("accuracy",Integer.class),s.getObject("condition_match",Integer.class),s.getObject("communication",Integer.class),
            s.getObject("punctuality",Integer.class),s.getObject("fulfillment",Integer.class),
            tags==null||tags.isEmpty()?List.of():List.of(tags.split(",")),
            s.getString("reply")==null?null:new Text(s.getString("reply"),instant(s,"replied_at")),
            s.getString("addition")==null?null:new Text(s.getString("addition"),instant(s,"added_at")));
    }
    private static final String SHARED=VALID_JOIN+messages("r")+PRIMARY+
            " JOIN review_windows published_window ON published_window.reservation_id=rv.id"+
            " WHERE d.public_body AND published_window.unlocked_at IS NOT NULL AND "+UNIQUE;
    public PageResponse<Published> published(long uid,String filter,int page,int size){
        page(page,size);people.active(uid);
        String where=SHARED+" AND r.reviewee_id=? AND "+switch(filter){
            case "ALL"->"1=1";case "GOOD"->"r.rating>=4";case "OK"->"r.rating=3";case "BAD"->"r.rating<3";
            case "TEXT"->"r.content IS NOT NULL";case "ADDED"->"h.body IS NOT NULL";
            case "SELLER"->"rv.seller_id=r.reviewee_id";case "BUYER"->"rv.buyer_id=r.reviewee_id";
            case "EXCHANGE"->"x.id IS NOT NULL";default->throw new ApiException(ErrorCode.VALIDATION_ERROR);
        };
        long total=db.queryForObject("SELECT COUNT(*) "+where,Long.class,uid);
        var rows=db.query("SELECT "+cols("r")+",IF(d.anonymous,NULL,r.reviewer_id) author,"
            +"IF(x.id IS NULL,p.intent_type,'EXCHANGE') kind,IF(rv.seller_id=r.reviewee_id,'SELLER','BUYER') role_name "
            +where+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",
            (s,n)->new Published(s.getObject("author",Long.class),s.getString("kind"),s.getString("role_name"),detail(s)),uid,size,page*size);
        return PageResponse.of(rows,page,size,total);
    }
    public PageResponse<Moderation> queue(int page,int size){
        page(page,size);
        long total=db.queryForObject("SELECT COUNT(*) "+SHARED,Long.class);
        var rows=db.query("SELECT "+cols("r")+",r.reviewee_id "+SHARED+" ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?",
            (s,n)->new Moderation(s.getLong(1),s.getLong("reviewee_id"),detail(s)),size,page*size);
        return PageResponse.of(rows,page,size,total);
    }
    private static final String CAN_WRITE="(a.id IS NULL AND (w.reservation_id IS NULL OR (w.unlocked_at IS NULL AND w.due_at>UTC_TIMESTAMP(3))))";
    private static final String WAITING="(w.reservation_id IS NOT NULL AND w.unlocked_at IS NULL)";
    private static final String OPEN="(w.reservation_id IS NULL OR w.unlocked_at IS NOT NULL)";
    private static final String ADDABLE="(w.unlocked_at IS NOT NULL AND w.unlocked_at+INTERVAL 30 DAY>UTC_TIMESTAMP(3))";
    private record Head(long id,long peer,String title,String type,boolean buyer,boolean mail,Instant due,Instant unlocked,
                        boolean write,boolean waiting,boolean add){}
    public PageResponse<Trade> trades(long me,String tab,Long reservation,int page,int size){
        page(page,size);
        String where="""
            FROM reservations rv JOIN products p ON p.id=rv.product_id AND p.listing_status='SOLD'
            LEFT JOIN review_windows w ON w.reservation_id=rv.id
            LEFT JOIN reviews a ON a.reservation_id=rv.id AND a.reviewer_id=?
            LEFT JOIN reviews z ON z.reservation_id=rv.id AND z.reviewee_id=?
            LEFT JOIN review_messages h ON h.review_id=a.id AND h.kind='ADDENDUM'
            LEFT JOIN review_details d ON d.review_id=a.id
            LEFT JOIN trade_arrangements ta ON ta.confirmed_reservation_id=rv.id
            """+PRIMARY+" WHERE rv.status='COMPLETED' AND (rv.buyer_id=? OR rv.seller_id=?) AND "+UNIQUE+
            (reservation==null?"":" AND rv.id="+reservation)+" AND "+switch(tab){
                case "ALL"->"1=1";case "PENDING"->CAN_WRITE;case "SENT"->"a.id IS NOT NULL";
                case "RECEIVED"->"z.id IS NOT NULL AND "+OPEN;
                case "WAITING"->"a.id IS NOT NULL AND "+WAITING;
                case "ADDABLE"->"a.id IS NOT NULL AND d.hidden_at IS NULL AND h.body IS NULL AND "+ADDABLE;
                case "ADDED"->"h.body IS NOT NULL";default->throw new ApiException(ErrorCode.VALIDATION_ERROR);
            };
        long total=db.queryForObject("SELECT COUNT(*) "+where,Long.class,me,me,me,me);
        var heads=db.query("""
            SELECT rv.id,IF(rv.buyer_id=?,rv.seller_id,rv.buyer_id),p.title,IF(x.id IS NULL,p.intent_type,'EXCHANGE'),
              rv.buyer_id=?,ta.trade_method='MAIL',w.due_at,w.unlocked_at,
            """+CAN_WRITE+","+WAITING+","+ADDABLE+" "+where+" ORDER BY rv.closed_at DESC,rv.id DESC LIMIT ? OFFSET ?",
            (s,n)->new Head(s.getLong(1),s.getLong(2),s.getString(3),s.getString(4),s.getBoolean(5),s.getBoolean(6),
                instant(s,"due_at"),instant(s,"unlocked_at"),s.getBoolean(9),s.getBoolean(10),s.getBoolean(11)),me,me,me,me,me,me,size,page*size);
        if(heads.isEmpty())return PageResponse.of(List.of(),page,size,total);
        Map<Long,Head> byId=new HashMap<>();
        Map<Long,PrivateReview> sent=new HashMap<>(),received=new HashMap<>();
        heads.forEach(h->byId.put(h.id,h));
        new NamedParameterJdbcTemplate(db).query("SELECT "+cols("r")+",r.reservation_id,r.reviewer_id "+SCORED+
            messages("r")+" WHERE r.reservation_id IN (:ids) AND (r.reviewer_id=:me OR (r.reviewee_id=:me "+VISIBLE+"))",
            Map.of("ids",byId.keySet(),"me",me),(org.springframework.jdbc.core.RowCallbackHandler)s->{
                Head head=byId.get(s.getLong("reservation_id"));
                boolean own=s.getLong("reviewer_id")==me,hidden=s.getObject("hidden_at")!=null;
                var detail=hidden?null:detail(s);
                (own?sent:received).put(head.id,new PrivateReview(s.getLong("id"),s.getBoolean("anonymous"),s.getBoolean("public_body"),
                    hidden,!hidden&&!own&&detail.reply()==null,!hidden&&own&&head.add&&detail.addendum()==null,detail));
            });
        return PageResponse.of(heads.stream().map(h->new Trade(h.id,h.peer,h.title,h.type,h.buyer,h.mail,h.due,h.unlocked,
            h.write,h.waiting,sent.get(h.id),received.get(h.id))).toList(),page,size,total);
    }
}
