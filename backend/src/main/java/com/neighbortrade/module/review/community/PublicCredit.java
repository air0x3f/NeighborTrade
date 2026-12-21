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

import java.math.BigDecimal;
import com.neighbortrade.module.product.engagement.CommunityService;
import com.neighbortrade.module.review.repository.ReviewRepository;
import com.neighbortrade.module.review.dto.ReviewSummaryResponse;
import static com.neighbortrade.module.review.repository.ReviewRepository.*;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class PublicCredit {
    private final JdbcTemplate db;
    private final CommunityService people;
    private final ReviewRepository reviews;
    public PublicCredit(JdbcTemplate db,CommunityService people,ReviewRepository reviews){
        this.db=db;this.people=people;this.reviews=reviews;
    }
    static final String PRIMARY="""
        LEFT JOIN exchange_proposals x ON x.first_reservation_id=rv.id
        LEFT JOIN exchange_proposals y ON y.second_reservation_id=rv.id
        LEFT JOIN reservation_bundle_items b ON b.reservation_id=rv.id
        """;
    static final String UNIQUE=" y.id IS NULL AND (x.id IS NOT NULL OR NOT EXISTS(SELECT 1 FROM exchange_snapshots z WHERE z.leg_id=rv.id)) AND (b.bundle_id IS NULL OR b.bundle_id=rv.id) ";
    public record Trades(long completed,long sold,long bought,long exchanges,long gifts){}
    public record Ratings(BigDecimal accuracy,BigDecimal conditionMatch,BigDecimal communication,BigDecimal punctuality,
            BigDecimal fulfillment,long sellerCount,Long sellerRate,long sellerPositive,long published){}
    public record Tag(String code,long count){}
    public record Report(Trades trades,ReviewSummaryResponse summary,Long positiveRate,Ratings ratings,List<Tag> top,List<String> badges){}
    static List<String> badges(Trades trades,Ratings ratings){
        var list=new ArrayList<String>();
        if(trades.completed()>=1)list.add("初次成交");
        if(trades.completed()>=20)list.add("交易达人");
        if(trades.exchanges()>=5)list.add("换物达人");
        if(trades.gifts()>=3)list.add("公益赠送者");
        if(ratings.sellerCount()>=10&&ratings.sellerPositive()*100>=95*ratings.sellerCount())list.add("好评卖家");
        return list;
    }
    public Report report(long id){
        people.active(id);
        var summary=reviews.summary(id).orElseThrow();
        var trades=db.queryForObject("""
            SELECT COUNT(*),SUM(rv.seller_id=? AND x.id IS NULL AND p.intent_type='SALE'),
              SUM(rv.buyer_id=? AND x.id IS NULL AND p.intent_type='SALE'),SUM(x.id IS NOT NULL),
              SUM(rv.seller_id=? AND x.id IS NULL AND p.intent_type='GIFT')
            FROM reservations rv JOIN products p ON p.id=rv.product_id AND p.listing_status='SOLD'
            """+PRIMARY+" WHERE (rv.buyer_id=? OR rv.seller_id=?) AND rv.status='COMPLETED' AND "+UNIQUE,
            (r,n)->new Trades(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5)),id,id,id,id,id);
        String from=SCORED+" LEFT JOIN review_details d ON d.review_id=r.id WHERE r.reviewee_id=? "+VISIBLE;
        var ratings=db.queryForObject("""
            SELECT ROUND(AVG(d.accuracy),2),ROUND(AVG(d.condition_match),2),ROUND(AVG(d.communication),2),
             ROUND(AVG(d.punctuality),2),ROUND(AVG(d.fulfillment),2),SUM(rv.seller_id=r.reviewee_id),
             ROUND(100*AVG(IF(rv.seller_id=r.reviewee_id,r.rating>=4,NULL))),
             SUM(rv.seller_id=r.reviewee_id AND r.rating>=4),SUM(d.public_body AND d.hidden_at IS NULL)
            """+from,(s,n)->new Ratings(s.getBigDecimal(1),s.getBigDecimal(2),s.getBigDecimal(3),s.getBigDecimal(4),
                s.getBigDecimal(5),s.getLong(6),s.getObject(7)==null?null:s.getLong(7),s.getLong(8),s.getLong(9)),id);
        var tags=db.query("""
            SELECT tag,COUNT(*) AS qty FROM (SELECT d.tags
            """+from+"""
             AND d.public_body AND d.hidden_at IS NULL AND d.tags<>'') t
             JOIN JSON_TABLE(CONCAT('["',REPLACE(t.tags,',','","'),'"]'),'$[*]' COLUMNS(tag VARCHAR(32) PATH '$')) j
             WHERE tag IN ('ACCURATE','FAST','FRIENDLY','PUNCTUAL','PACKED','CLEAN','SMOOTH','TRUST','SWAP')
             GROUP BY tag ORDER BY qty DESC,tag LIMIT 5
            """,(r,n)->new Tag(r.getString(1),r.getLong(2)),id);
        return new Report(trades,summary,summary.totalCount()==0?null:
            Math.round(100d*(summary.fourStarCount()+summary.fiveStarCount())/summary.totalCount()),ratings,tags,badges(trades,ratings));
    }
}
