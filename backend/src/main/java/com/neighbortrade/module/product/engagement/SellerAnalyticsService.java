package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import static com.neighbortrade.module.product.engagement.Engagement.*;
import static com.neighbortrade.module.product.engagement.EngagementRepository.*;

@Service
@Transactional(readOnly=true)
public class SellerAnalyticsService {
    private final NamedParameterJdbcTemplate db;
    private final EngagementRepository repo;

    public SellerAnalyticsService(NamedParameterJdbcTemplate db, EngagementRepository repo) {
        this.db=db;
        this.repo=repo;
    }

    private static final String METRICS = """
            SELECT p.id,p.title,
              COALESCE((SELECT SUM(views) FROM product_activity_daily d WHERE d.product_id=p.id),0) AS views,
              (SELECT COUNT(*) FROM product_favorites f WHERE f.product_id=p.id) AS favorites
            FROM products p WHERE p.seller_id=:uid
            """;

    private static final String EXCHANGE = """
            LEFT JOIN exchange_proposals x ON x.first_reservation_id=r.id
            LEFT JOIN exchange_proposals y ON y.second_reservation_id=r.id
            """;

    public List<ItemStats> items(long uid,List<Long> requested) {
        var keys=ids(requested);
        String sql="""
                WITH items AS (%s AND p.id IN (:ids))
                SELECT i.id,i.views,COALESCE((SELECT SUM(views) FROM product_activity_daily d
                    WHERE d.product_id=i.id AND activity_day BETWEEN UTC_DATE()-INTERVAL 6 DAY AND UTC_DATE()),0),
                    i.favorites,(SELECT COUNT(*) FROM reservations r %s
                    WHERE r.product_id=i.id AND x.id IS NULL AND y.id IS NULL AND NOT EXISTS(SELECT 1 FROM exchange_snapshots z WHERE z.leg_id=r.id))
                FROM items i
                """.formatted(METRICS,EXCHANGE);
        var result=db.query(sql,repo.params().addValue("uid",uid).addValue("ids",keys),
                (r,n)->new ItemStats(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5)));
        if (result.size()!=keys.size()) throw new ApiException(ErrorCode.NOT_FOUND);
        return result;
    }

    public Dashboard summary(long uid,Long id) {
        var args=repo.params().addValue("uid",uid).addValue("id",id);
        String scope=id==null?"":" AND p.id=:id";
        if (id!=null && db.queryForObject("SELECT COUNT(*) FROM products p WHERE p.seller_id=:uid"+scope,args,Integer.class)==0)
            throw new ApiException(ErrorCode.NOT_FOUND);

        long listed=db.queryForObject("SELECT COUNT(*)"+FROM+" WHERE "+publicRows()+" AND p.seller_id=:uid"+scope,args,Long.class);
        String totals="""
                WITH items AS (%s), ranked AS (
                  SELECT *,ROW_NUMBER() OVER (ORDER BY views DESC,id DESC) AS v,
                           ROW_NUMBER() OVER (ORDER BY favorites DESC,id DESC) AS f FROM items
                )
                SELECT SUM(views),SUM(favorites),
                  MAX(IF(v=1,id,NULL)),MAX(IF(v=1,title,NULL)),MAX(views),
                  MAX(IF(f=1,id,NULL)),MAX(IF(f=1,title,NULL)),MAX(favorites) FROM ranked
                """.formatted(METRICS+scope);
        record Totals(long views,long favorites,Rank topViews,Rank topFavorites) {}
        var data=db.queryForObject(totals,args,(r,n)->new Totals(r.getLong(1),r.getLong(2),
                r.getLong(5)==0?null:new Rank(r.getLong(3),r.getString(4),r.getLong(5)),
                r.getLong(8)==0?null:new Rank(r.getLong(6),r.getString(7),r.getLong(8))));

        String sales="""
                WITH transactions AS (
                  SELECT CASE WHEN x.id IS NOT NULL OR y.id IS NOT NULL THEN 'X'
                              WHEN b.bundle_id IS NOT NULL THEN 'B'
                              WHEN w.reservation_id IS NOT NULL THEN 'W' ELSE 'R' END AS kind,
                         COALESCE(x.id,y.id,b.bundle_id,r.id) AS reference_id,
                         MIN(r.status='COMPLETED') AS complete
                  FROM reservations r JOIN products p ON p.id=r.product_id
                  %s
                  LEFT JOIN reservation_bundle_items b ON b.reservation_id=r.id
                  LEFT JOIN reservation_waitlist w ON w.reservation_id=r.id
                  WHERE p.seller_id=:uid %s GROUP BY kind,reference_id
                )
                SELECT SUM(kind='R'),SUM(kind='W'),SUM(kind='B'),SUM(kind='X'),SUM(complete) FROM transactions
                """.formatted(EXCHANGE,scope);
        var trade=db.queryForObject(sales,args,(r,n)->new Sales(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5)));

        String trend="""
                WITH RECURSIVE days(day_key) AS (
                 SELECT UTC_DATE()-INTERVAL 6 DAY UNION ALL SELECT day_key+INTERVAL 1 DAY FROM days WHERE day_key<UTC_DATE()
                ), daily AS (
                 SELECT activity_day,SUM(views) v,SUM(additions) f FROM product_activity_daily d
                 JOIN products p ON p.id=d.product_id WHERE p.seller_id=:uid %s
                 AND activity_day>=UTC_DATE()-INTERVAL 6 DAY GROUP BY activity_day
                )
                SELECT day_key,v,f FROM days LEFT JOIN daily ON day_key=activity_day ORDER BY day_key
                """.formatted(scope);
        var series=db.query(trend,args,(r,n)->new Day(r.getObject(1,LocalDate.class),r.getLong(2),r.getLong(3)));
        return new Dashboard(listed,data.views(),data.favorites(),trade,series,data.topViews(),data.topFavorites());
    }

    /** Cohort = sessions opened in the last N UTC dates. Each root contributes at most once. */
    public java.util.Map<String,Object> offers(long uid,Long product,int days) {
        if(days!=7 && days!=30)throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var args=repo.params().addValue("uid",uid).addValue("product",product).addValue("days",days-1);
        if(product!=null && db.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=:uid AND id=:product",args,Integer.class)!=1)
            throw new ApiException(ErrorCode.NOT_FOUND);
        String scope=product==null?"":" AND EXISTS(SELECT 1 FROM negotiation_items i WHERE i.deal_id=d.id AND i.product_id=:product)";
        String cohort="""
             FROM negotiations d LEFT JOIN reservations r ON r.id=d.trade_id
             WHERE d.seller=:uid AND d.created>=DATE_SUB(UTC_DATE(),INTERVAL :days DAY)
             """+scope;
        String gross=product==null?"d.original":"(SELECT price FROM negotiation_items i WHERE i.deal_id=d.id AND product_id=:product)";
        String net=product==null?"d.latest":"(SELECT final_price FROM negotiation_items i WHERE i.deal_id=d.id AND product_id=:product)";
        String sql="""
            WITH cohort AS (SELECT d.*,r.status AS outcome,%s AS baseAmount,%s AS agreedAmount,
               (SELECT COUNT(*) FROM negotiation_items i WHERE i.deal_id=d.id) AS items,
               (SELECT MIN(happened) FROM offer_commands o WHERE o.deal_id=d.id AND actor=:uid) AS responded
            %s)
            SELECT COUNT(*) AS sessions,SUM(turn) AS rounds,SUM(CEIL(turn/2)) AS received,
              SUM(state='ACCEPTED') AS accepted,SUM(IFNULL(outcome='COMPLETED',0)) AS completed,
              SUM(IFNULL(outcome IN ('CANCELLED','FORCE_TERMINATED'),0)) AS cancelled,
              SUM(state='REJECTED') AS rejected,SUM(state='WITHDRAWN') AS withdrawn,SUM(state='EXPIRED') AS expired,
              ROUND(AVG(turn),2) AS avgRounds,ROUND(AVG(TIMESTAMPDIFF(SECOND,created,responded)),1) AS responseSeconds,
              ROUND(AVG(IF(outcome='COMPLETED',baseAmount-agreedAmount,NULL)),2) AS meanSaving,
              ROUND(AVG(IF(outcome='COMPLETED',100*agreedAmount/NULLIF(baseAmount,0),NULL)),2) AS percentOfList,
              SUM(IF(outcome='COMPLETED',agreedAmount,0)) AS completedAmount,
              SUM(IF(outcome='COMPLETED' AND items>1,baseAmount-agreedAmount,0)) AS bundleSaving
            FROM cohort
            """.formatted(gross,net,cohort);
        var totals=db.queryForMap(sql,args);
        totals.putAll(db.queryForMap("""
            SELECT COUNT(*) AS active,COALESCE(SUM(d.recipient=:uid),0) AS pending FROM negotiations d
            WHERE d.seller=:uid AND d.state='ACTIVE' AND d.expires>UTC_TIMESTAMP(3) AND NOT EXISTS(
             SELECT 1 FROM negotiation_items i JOIN products p ON p.id=i.product_id WHERE i.deal_id=d.id AND i.revision<>p.trade_version)
            """+scope,args));
        totals.putAll(db.queryForMap("""
            SELECT SUM(s.price) AS listAmount FROM reservations r JOIN reservation_snapshots s ON s.reservation_id=r.id
            WHERE r.status='COMPLETED' AND r.seller_id=:uid AND s.intent_type='SALE'
             AND r.created_at>=DATE_SUB(UTC_DATE(),INTERVAL :days DAY)
             AND NOT EXISTS(SELECT 1 FROM negotiation_items i WHERE i.trade_leg=r.id)
             AND NOT EXISTS(SELECT 1 FROM exchange_snapshots z WHERE z.leg_id=r.id) AND NOT EXISTS(SELECT 1 FROM exchange_proposals e WHERE r.id IN(e.first_reservation_id,e.second_reservation_id))
            """+(product==null?"":" AND r.product_id=:product"),args));
        String incoming="""
            FROM offer_rounds o JOIN negotiations d ON o.deal_id=d.id
            WHERE d.seller=:uid AND o.author=d.buyer AND o.sent>=DATE_SUB(UTC_DATE(),INTERVAL :days DAY)
            """+scope;
        totals.put("trend",db.queryForList("SELECT DATE(o.sent) AS day,COUNT(*) AS offers,ROUND(AVG(o.amount),2) AS average "+incoming+" GROUP BY DATE(o.sent) ORDER BY day",args));
        totals.put("ranking",db.queryForList("""
            SELECT i.product_id AS productId,MAX(i.title) AS title,COUNT(*) AS sessions FROM negotiation_items i
            JOIN negotiations d ON d.id=i.deal_id WHERE d.seller=:uid AND d.created>=DATE_SUB(UTC_DATE(),INTERVAL :days DAY)
            """+(product==null?"":" AND i.product_id=:product")+" GROUP BY i.product_id ORDER BY sessions DESC,productId LIMIT 10",args));
        return totals;
    }
}
