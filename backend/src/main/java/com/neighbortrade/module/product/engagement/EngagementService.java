package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.UUID;
import static com.neighbortrade.module.product.engagement.Engagement.*;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class EngagementService {
    private final EngagementRepository repo;
    private final JdbcTemplate db;
    private final SecretKeySpec key;

    public EngagementService(EngagementRepository repo, JdbcTemplate db, @Value("${neighbortrade.jwt.secret}") String secret) {
        this.repo = repo;
        this.db = db;
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256");
    }

    byte[] fingerprint(String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Transactional(readOnly = true)
    public List<Counters> counters(long uid, List<Long> ids) { return repo.counters(uid,ids); }

    @Transactional(readOnly = true)
    public PageResponse<Entry> feed(long uid, boolean favorite, int page, int size, String intent, String state, String q) {
        return repo.feed(uid,favorite,page,size,intent,state,q);
    }

    public Counters favorite(long uid,long id) {
        repo.lock(id);
        var current = repo.one(uid,id);
        if (current.sellerId()==uid) throw new ApiException(ErrorCode.FORBIDDEN);
        if (current.favorite()) return current;
        db.update("INSERT INTO product_favorites(user_id,product_id,created_at) VALUES (?,?,UTC_TIMESTAMP(3))",uid,id);
        increment(id,0,1);
        return repo.one(uid,id);
    }

    public void alert(long uid,long id,boolean enabled) {
        repo.lock(id);
        if (enabled) {
            var data = repo.one(uid,id);
            check(data.sellerId()!=uid && data.favorite() && "SALE".equals(
                    db.queryForObject("SELECT intent_type FROM products WHERE id=?",String.class,id)));
        }
        db.update("UPDATE product_favorites SET " + (enabled ? "alert_since=COALESCE(alert_since,UTC_TIMESTAMP(3))"
                : "alert_since=NULL,pending_notice=NULL") + " WHERE product_id=? AND user_id=?",id,uid);
    }

    public void remove(long uid,boolean favorite,List<Long> ids) {
        if (!favorite) lockPreferences(uid);
        repo.delete(uid,favorite,ids);
    }

    public void clear(long uid) {
        lockPreferences(uid);
        db.update("DELETE FROM product_footprints WHERE user_id=?",uid);
    }

    private void lockPreferences(long uid) {
        db.update("""
                INSERT INTO browsing_preferences(user_id,updated_at) VALUES (?,UTC_TIMESTAMP(3))
                ON DUPLICATE KEY UPDATE user_id=user_id
                """,uid);
    }

    @Transactional(readOnly = true)
    public boolean enabled(long uid) {
        return db.queryForObject("SELECT COALESCE((SELECT enabled FROM browsing_preferences WHERE user_id=?),1)",Boolean.class,uid);
    }

    public void privacy(long uid,boolean enabled) {
        lockPreferences(uid);
        db.update("UPDATE browsing_preferences SET enabled=?,updated_at=UTC_TIMESTAMP(3) WHERE user_id=?",enabled,uid);
    }

    private void increment(long id,int views,int additions) {
        db.update("""
                INSERT INTO product_activity_daily(product_id,activity_day,views,additions)
                VALUES (?,UTC_DATE(),?,?) ON DUPLICATE KEY UPDATE views=views+?,additions=additions+?
                """,id,views,additions,views,additions);
    }

    public Counters view(long uid, long id, UUID guest) {
        check(uid>0 || guest!=null);
        repo.lock(id);
        var current = repo.one(uid,id);
        if (current.sellerId()==uid) return current;
        if (uid>0) {
            lockPreferences(uid);
            if (enabled(uid)) {
                db.update("""
                        INSERT INTO product_footprints(user_id,product_id,viewed_at) VALUES (?,?,UTC_TIMESTAMP(3))
                        ON DUPLICATE KEY UPDATE viewed_at=UTC_TIMESTAMP(3)
                        """,uid,id);
                db.update("""
                        DELETE FROM product_footprints WHERE user_id=? AND product_id IN
                        (SELECT product_id FROM (SELECT product_id FROM product_footprints
                        WHERE user_id=? ORDER BY viewed_at DESC,product_id DESC LIMIT 500,1) expired)
                        """,uid,uid);
            }
        }
        byte[] hash = fingerprint("view:"+id+":"+(uid>0?"u"+uid:"g"+guest));
        if (db.queryForObject("""
                SELECT COUNT(*) FROM product_view_guards WHERE product_id=? AND viewer_hash=?
                AND counted_at > UTC_TIMESTAMP(3)-INTERVAL 30 MINUTE
                """,Integer.class,id,hash)==0) {
            db.update("""
                    INSERT INTO product_view_guards VALUES (?,?,UTC_TIMESTAMP(3))
                    ON DUPLICATE KEY UPDATE counted_at=UTC_TIMESTAMP(3)
                    """,id,hash);
            increment(id,1,0);
        }
        return repo.one(uid,id);
    }
}
