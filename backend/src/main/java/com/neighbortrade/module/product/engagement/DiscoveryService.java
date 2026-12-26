package com.neighbortrade.module.product.engagement;

import com.neighbortrade.module.product.service.PublicProductService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import static com.neighbortrade.module.product.engagement.Engagement.*;
import static com.neighbortrade.module.product.engagement.EngagementRepository.*;

@Service
@Transactional(readOnly = true)
public class DiscoveryService {
    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate named;
    private final EngagementRepository repo;
    private final EngagementService engagement;
    private final PublicProductService products;

    @Value("${neighbortrade.tasks.enabled:true}")
    private boolean tasks;

    public DiscoveryService(JdbcTemplate db, NamedParameterJdbcTemplate named, EngagementRepository repo,
                            EngagementService engagement, PublicProductService products) {
        this.db=db;
        this.named=named;
        this.repo=repo;
        this.engagement=engagement;
        this.products=products;
    }

    public List<String> history(long uid) {
        return db.queryForList("SELECT keyword FROM search_history WHERE user_id=? ORDER BY searched_at DESC,keyword LIMIT 20",String.class,uid);
    }

    @Transactional
    public void save(long uid,String input) {
        String term = keyword(input);
        db.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,uid);
        if(db.queryForObject("SELECT COUNT(*) FROM account_privacy WHERE user_id=? AND preferences->>'$.search'='false'",Integer.class,uid)>0)return;
        db.update("""
                INSERT INTO search_history(user_id,keyword,searched_at) VALUES (?,?,UTC_TIMESTAMP(3))
                ON DUPLICATE KEY UPDATE searched_at=UTC_TIMESTAMP(3),keyword=?
                """,uid,term,term);
        db.update("""
                DELETE FROM search_history WHERE user_id=? AND keyword IN
                (SELECT keyword FROM (SELECT keyword FROM search_history WHERE user_id=?
                ORDER BY searched_at DESC,keyword LIMIT 20,1) expired)
                """,uid,uid);
        // Public vocabulary is limited to active taxonomy labels. Arbitrary private text is never promoted.
        if (term.matches("[\\p{IsHan}a-zA-Z]{2,32}") && named.queryForObject(
                "SELECT COUNT(*) FROM categories WHERE id IN (:cats) AND name=:term",repo.params().addValue("term",term),Integer.class)>0) {
            db.update("""
                    INSERT INTO search_samples VALUES (?,?,UTC_TIMESTAMP(3))
                    ON DUPLICATE KEY UPDATE searched_at=UTC_TIMESTAMP(3)
                    """,term,engagement.fingerprint("search:"+term.toLowerCase(Locale.ROOT)+":"+uid));
        }
    }

    @Transactional
    public void forget(long uid,String input) {
        if (input==null) db.update("DELETE FROM search_history WHERE user_id=?",uid);
        else db.update("DELETE FROM search_history WHERE user_id=? AND keyword=?",uid,keyword(input));
    }

    public List<String> hot() {
        return named.queryForList("""
                SELECT keyword FROM search_samples WHERE searched_at>=UTC_TIMESTAMP(3)-INTERVAL 7 DAY
                AND keyword IN (SELECT name FROM categories WHERE id IN (:cats))
                GROUP BY keyword HAVING COUNT(*)>=3 ORDER BY COUNT(*) DESC,MAX(searched_at) DESC,keyword LIMIT 10
                """,repo.params(),String.class);
    }

    public List<String> suggest(String input) {
        String term=keyword(input);
        String sql="SELECT p.title"+FROM+" WHERE "+publicRows()+" AND LOCATE(:term,p.title)>0 AND CHAR_LENGTH(p.title)<=100"
                +" GROUP BY p.title ORDER BY LOCATE(:term,p.title),MAX(p.published_at) DESC,p.title LIMIT 8";
        return named.queryForList(sql,repo.params().addValue("term",term),String.class);
    }

    public List<Suggestion> similar(long id) {
        var source=products.detail(id);
        var params=repo.params().addValue("id",id).addValue("seller",source.seller().id())
                .addValue("cat",source.category().id()).addValue("price",source.price())
                .addValue("intent",source.intentType()).addValue("city",source.cityCode())
                .addValue("quality",source.conditionCode().name()).addValue("prefix",source.title().strip());
        String sql="""
                WITH candidate AS (
                    SELECT p.id,p.title,p.price,p.intent_type,p.published_at,p.condition_code,p.city_code,%s AS cover
                    %s WHERE %s AND NOT %s AND p.category_id=:cat AND p.id<>:id AND p.seller_id<>:seller
                    ORDER BY p.published_at DESC,p.id DESC LIMIT 120
                )
                SELECT id,title,price,intent_type,cover,
                    40 + IF(LEFT(title,2)=LEFT(:prefix,2),18,0)
                    + IF(ABS(price-:price)<=:price*0.20,12,0)
                    + IF(condition_code=:quality,8,0) + IF(city_code=:city,8,0)
                    + IF(intent_type=:intent,10,0) + IF(published_at>=UTC_TIMESTAMP()-INTERVAL 7 DAY,4,0) AS score
                FROM candidate ORDER BY score DESC,published_at DESC,id DESC LIMIT 6
                """.formatted(COVER,FROM+IMAGES,publicRows(),BUSY);
        return named.query(sql,params,(r,n)->new Suggestion(r.getLong(1),r.getString(2),r.getBigDecimal(3),
                r.getString(4),r.getString(5),r.getInt(6)));
    }

    @Scheduled(fixedDelay=900000, initialDelay=60000)
    @Transactional
    public void expire() {
        if (!tasks) return;
        db.update("DELETE FROM product_view_guards WHERE counted_at<UTC_TIMESTAMP()-INTERVAL 30 MINUTE LIMIT 5000");
        db.update("DELETE FROM search_samples WHERE searched_at<UTC_TIMESTAMP()-INTERVAL 7 DAY LIMIT 5000");
    }
}
