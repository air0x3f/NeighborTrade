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
                    WHERE r.product_id=i.id AND x.id IS NULL AND y.id IS NULL)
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

        long listed=db.queryForObject("SELECT COUNT(*)"+FROM+" WHERE "+PUBLIC+" AND p.seller_id=:uid"+scope,args,Long.class);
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
}
