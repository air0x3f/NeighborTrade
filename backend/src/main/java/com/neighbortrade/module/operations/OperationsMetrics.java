package com.neighbortrade.module.operations;

import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.neighbortrade.module.operations.OperationsService.*;

@Service
public class OperationsMetrics {
    private final NamedParameterJdbcTemplate db;
    public OperationsMetrics(NamedParameterJdbcTemplate db){this.db=db;}
    public record Filter(LocalDate start, LocalDate end, Long category, Long space, String intent){
        public Filter{
            valid(start!=null && end!=null && !end.isBefore(start) && start.getYear()>=2000 &&
                    !end.isAfter(LocalDate.now(ZoneId.of("Asia/Shanghai"))) && ChronoUnit.DAYS.between(start,end)<31);
            if(intent==null || intent.isBlank())intent="ALL";
            valid(Set.of("ALL","SALE","GIFT","EXCHANGE").contains(intent));
        }
        boolean global(){return space==null&&category==null&&intent.equals("ALL");}
        public String range(){return start+" ~ "+end+" / 北京时间 / 分类 "+category+" / 社区 "+space+" / "+intent;}
        Map<String,Object> args(){
            var a=new HashMap<String,Object>();
            a.put("cat",category);a.put("space",space);a.put("intent",intent);
            a.put("lo",start.atStartOfDay().minusHours(8));a.put("hi",end.plusDays(1).atStartOfDay().minusHours(8));
            a.put("first",start);a.put("last",end);
            return a;
        }
    }
    // Root is the same as TradeReceiptService. Do not multiply legs by joining replies.
    static final String LEGS="""
       FROM reservations r JOIN reservation_snapshots s ON s.reservation_id=r.id
       JOIN products p ON p.id=r.product_id
       LEFT JOIN reservation_bundle_items b ON b.reservation_id=r.id
       LEFT JOIN exchange_snapshots x ON x.leg_id=r.id
       LEFT JOIN exchange_proposals e ON e.id=x.proposal_id OR
          (x.leg_id IS NULL AND (e.first_reservation_id=r.id OR e.second_reservation_id=r.id))
       LEFT JOIN negotiation_items ni ON ni.trade_leg=r.id
       """;
    private static final String ROOT="COALESCE(b.bundle_id,e.first_reservation_id,r.id)";
    private static final String PRODUCT=" (:cat IS NULL OR p.category_id=:cat) AND (:space IS NULL OR p.space_id=:space) AND (:intent='ALL' OR p.intent_type=:intent) ";
    private static final String FILTER=PRODUCT.replace("p.intent_type","s.intent_type");
    private static final String SALE="r.status='COMPLETED' AND s.intent_type='SALE' AND e.id IS NULL";
    public record Summary(Map<String,Object> values, List<Map<String,Object>> days, List<Map<String,Object>> popular){}
    public record Board(String refreshed,String range,Summary current,Summary previous,Map<String,Object> snapshot){}
    private Map<String,Object> aggregate(String sql,Map<String,Object> args){
        return new LinkedHashMap<>(db.queryForMap(sql,args));
    }
    private static Object rate(Map<String,Object> m,String key,boolean mature){
        long den=id(m,key+"Base");
        return !mature?"观察中":den==0?"暂无可比数据":BigDecimal.valueOf(id(m,key+"Hit")*100)
            .divide(BigDecimal.valueOf(den),2,RoundingMode.HALF_UP)+"%";
    }
    private Summary period(Filter f,boolean detail){
        var a=f.args();
        var values=aggregate("""
            SELECT COUNT(DISTINCT r.buyer_id) activeBuyers,COUNT(DISTINCT %1$s) reservations,
            COUNT(DISTINCT %1$s) completionBase,
            COUNT(DISTINCT IF(r.status='COMPLETED' AND r.closed_at<r.created_at+INTERVAL 7 DAY,%1$s,NULL)) completionHit,
            COUNT(DISTINCT r.buyer_id) retentionBase,
            COUNT(DISTINCT IF(EXISTS(SELECT 1 FROM reservations later WHERE later.buyer_id=r.buyer_id
              AND later.created_at>=r.created_at+INTERVAL 1 DAY AND later.created_at<r.created_at+INTERVAL 7 DAY),r.buyer_id,NULL)) retentionHit
            %2$s WHERE r.created_at>=:lo AND r.created_at<:hi AND %3$s
            """.formatted(ROOT,LEGS,FILTER),a);
        values.putAll(aggregate("""
            SELECT COUNT(DISTINCT IF(r.status='COMPLETED',%1$s,NULL)) completed,
              COUNT(DISTINCT IF(r.status='CANCELLED',%1$s,NULL)) cancelled,
              COUNT(DISTINCT IF(r.status='COMPLETED' AND e.id IS NOT NULL,%1$s,NULL)) swaps,
              COUNT(DISTINCT IF(r.status='COMPLETED',r.id,NULL)) items,
              COALESCE(SUM(IF(%2$s,COALESCE(ni.final_price,s.price),0)),0) amount
            %3$s WHERE r.closed_at>=:lo AND r.closed_at<:hi AND %4$s
            """.formatted(ROOT,SALE,LEGS,FILTER),a));
        values.putAll(aggregate("SELECT COUNT(DISTINCT "+ROOT+") accepted "+LEGS+
            " WHERE r.accepted_at>=:lo AND r.accepted_at<:hi AND "+FILTER,a));
        values.putAll(aggregate("SELECT COUNT(*) published FROM products p WHERE p.published_at>=:lo AND p.published_at<:hi AND "+PRODUCT,a));
        values.putAll(aggregate("""
            SELECT COALESCE(SUM(d.views),0) views,COALESCE(SUM(d.additions),0) favorites
            FROM product_activity_daily d JOIN products p ON p.id=d.product_id WHERE activity_day BETWEEN :first AND :last AND
            """+PRODUCT,a));
        values.putAll(aggregate("""
            SELECT COUNT(DISTINCT n.id) inquiryBase,
              COUNT(DISTINCT IF(n.trade_id IS NOT NULL AND r.created_at<n.created+INTERVAL 7 DAY,n.id,NULL)) inquiryHit
            FROM negotiations n JOIN negotiation_items i ON i.deal_id=n.id JOIN products p ON p.id=i.product_id
            LEFT JOIN reservations r ON r.id=n.trade_id WHERE n.created>=:lo AND n.created<:hi AND
            """+PRODUCT,a));
        values.putAll(aggregate("""
            SELECT COUNT(DISTINCT m.reservation_id) verified FROM meet_proofs m JOIN reservations r ON r.id=m.reservation_id
            JOIN products p ON p.id=r.product_id JOIN reservation_snapshots s ON s.reservation_id=r.id
            WHERE m.consumed>=:lo AND m.consumed<:hi AND
            """+FILTER,a));
        if(f.global()){
            values.putAll(aggregate("SELECT COUNT(*) registrations FROM users WHERE created_at>=:lo AND created_at<:hi",a));
            values.putAll(aggregate("""
                SELECT COUNT(*) reports,ROUND(AVG(TIMESTAMPDIFF(SECOND,created,resolved))/60,2) minutes
                FROM ops_reports WHERE created>=:lo AND created<:hi
                """,a));
            values.putAll(aggregate("""
                SELECT COUNT(DISTINCT d.id) demandBase,
                 COUNT(DISTINCT IF(r.created_at<d.published+INTERVAL 7 DAY,d.id,NULL)) demandHit
                FROM demands d LEFT JOIN demand_replies dr ON dr.demand_id=d.id
                LEFT JOIN exchange_proposals xp ON xp.id=dr.proposal_id
                LEFT JOIN reservations r ON r.id=COALESCE(dr.trade_id,xp.first_reservation_id)
                WHERE d.published>=:lo AND d.published<:hi
                """,a));
        }
        boolean mature=f.end.plusDays(7).isBefore(LocalDate.now(ZoneId.of("Asia/Shanghai")));
        for(String key:List.of("completion","retention","inquiry","demand")){
            if(!values.containsKey(key+"Base"))continue;
            values.put(key+"Rate",rate(values,key,mature));
            values.remove(key+"Hit");
        }
        values.remove("completionBase");values.remove("retentionBase");
        if(!f.global() && id(values,"completed")<3)values.put("amount",null);
        if(!detail)return new Summary(values,List.of(),List.of());
        var days=db.queryForList("""
            SELECT DATE_FORMAT(r.closed_at+INTERVAL 8 HOUR,'%%Y-%%m-%%d') dayKey,
              COUNT(DISTINCT %1$s) completed,COUNT(DISTINCT r.id) items,
              SUM(IF(%2$s,COALESCE(ni.final_price,s.price),0)) amount
            %3$s WHERE r.status='COMPLETED' AND r.closed_at>=:lo AND r.closed_at<:hi AND %4$s
            GROUP BY dayKey HAVING COUNT(DISTINCT %1$s)>=3 ORDER BY dayKey
            """.formatted(ROOT,SALE,LEGS,FILTER),a);
        var popular=db.queryForList("""
            SELECT CAST(p.category_id AS CHAR) categoryId,c.name,COUNT(DISTINCT %1$s) reservations
            %2$s JOIN categories c ON c.id=p.category_id WHERE r.created_at>=:lo AND r.created_at<:hi AND %3$s
            GROUP BY p.category_id,c.name HAVING COUNT(DISTINCT %1$s)>=3 ORDER BY reservations DESC,p.category_id LIMIT 10
            """.formatted(ROOT,LEGS,FILTER),a);
        return new Summary(values,days,popular);
    }
    @Transactional(readOnly=true)
    public Board board(AuthenticatedUser u,Filter f){
        ops(u);
        var prev=new Filter(f.start.minusDays(ChronoUnit.DAYS.between(f.start,f.end)+1),f.start.minusDays(1),f.category,f.space,f.intent);
        var snap=aggregate("""
            SELECT COUNT(*) listed FROM products p JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id
            WHERE p.audit_status='APPROVED' AND p.listing_status='LISTED' AND s.status='ACTIVE' AND c.is_active=1
            AND NOT EXISTS(SELECT 1 FROM reservations r WHERE r.active_product_id=p.id) AND
            """+PRODUCT,f.args());
        snap.putAll(aggregate("""
            SELECT (SELECT COUNT(*) FROM scheduled_tasks WHERE status='DEAD') dead,
             (SELECT COUNT(*) FROM scheduled_tasks WHERE status='PENDING' AND scheduled_at<=UTC_TIMESTAMP()) overdue,
             (SELECT COUNT(*) FROM products WHERE audit_status='PENDING' AND listing_status='DRAFT') pendingProducts,
             (SELECT COUNT(*) FROM ops_reports WHERE state<>'CLOSED') openReports
            """,f.args()));
        return new Board(Instant.now().toString(),f.range(),period(f,true),period(prev,false),snap);
    }
}
