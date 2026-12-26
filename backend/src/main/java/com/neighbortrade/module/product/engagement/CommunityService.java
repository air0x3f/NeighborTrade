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
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import static com.neighbortrade.module.product.engagement.Community.*;
import static com.neighbortrade.module.product.engagement.Engagement.*;
import static com.neighbortrade.module.product.engagement.EngagementRepository.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class CommunityService {
    private final com.neighbortrade.module.user.service.AccountAccessService access;
    final JdbcTemplate db;
    final NamedParameterJdbcTemplate sql;
    final EngagementRepository products;
    final SnowflakeIdGenerator ids;
    final NotificationOutboxService notices;
    public CommunityService(JdbcTemplate db,NamedParameterJdbcTemplate sql,EngagementRepository products,
                            SnowflakeIdGenerator ids,NotificationOutboxService notices,com.neighbortrade.module.user.service.AccountAccessService access){
        this.access=access;
        this.db=db;this.sql=sql;this.products=products;this.ids=ids;this.notices=notices;
    }

    static final String ACTIVE="""
        u.status='ACTIVE' AND NOT EXISTS (SELECT 1 FROM account_closures ac WHERE ac.active_owner=u.id) AND NOT EXISTS (SELECT 1 FROM punishments ban WHERE ban.user_id=u.id
        AND ban.status='ACTIVE' AND ban.scope_code IN ('ACCOUNT','LOGIN','ALL')
        AND ban.start_at<=UTC_TIMESTAMP(3) AND (ban.is_permanent=1 OR ban.end_at>UTC_TIMESTAMP(3)))
        """;
    static List<String> words(String s){return s==null||s.isBlank()?List.of():List.of(s.split(","));}
    void lock(long id){
        if(db.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE",Long.class,id).isEmpty())
            throw new ApiException(ErrorCode.NOT_FOUND);
    }
    public void active(long id){
        if(db.queryForObject("SELECT COUNT(*) FROM users u WHERE u.id=? AND "+ACTIVE,Integer.class,id)==0)
            throw new ApiException(ErrorCode.NOT_FOUND);
    }
    void audit(long actor,String action,long id,boolean admin){
        db.update("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES (?,?,?,?,'USER',?,?)",
                ids.nextId(),admin?"ADMIN":"USER",actor,action,id,action);
    }
    long count(long uid,boolean fans){
        return db.queryForObject("SELECT COUNT(*) FROM user_follows f JOIN users u ON u.id=f."+
                (fans?"follower_id WHERE target_id":"target_id WHERE follower_id")+"=? AND f.active AND "+ACTIVE,Long.class,uid);
    }
    public Mine mine(long id){
        Settings settings=db.queryForObject("""
            SELECT u.display_name,c.* FROM users u LEFT JOIN community_profiles c ON c.user_id=u.id WHERE u.id=?
            """,(r,n)->new Settings(r.getString(1),Objects.toString(r.getString("bio"),""),Objects.toString(r.getString("signature"),""),
            Objects.toString(r.getString("province"),""),Objects.toString(r.getString("city"),""),Objects.toString(r.getString("area"),""),
            words(r.getString("interests")),Objects.toString(r.getString("preference"),"ALL"),
            r.getBoolean("show_bio"),r.getBoolean("show_city"),r.getBoolean("show_signature"),r.getBoolean("show_interests"),
            r.getBoolean("show_following_count"),r.getBoolean("show_fan_count"),r.getBoolean("show_following"),r.getBoolean("show_fans"),
            r.getObject("user_id")==null||r.getBoolean("notify_fans"),r.getObject("user_id")==null||r.getBoolean("notify_items"),
            r.getObject("user_id")==null||r.getBoolean("anonymous_reviews"),r.getBoolean("public_reviews")),id);
        return new Mine(settings,db.queryForObject("SELECT COUNT(*) FROM product_favorites WHERE user_id=?",Long.class,id),
                db.queryForObject("SELECT COUNT(*) FROM notifications WHERE recipient_id=? AND delivery_status='SENT' AND read_at IS NULL",Long.class,id),
                db.queryForObject("SELECT MAX(id) FROM avatar_versions WHERE user_id=? AND state='APPROVED'",Long.class,id),count(id,false),count(id,true));
    }
    public Mine save(long id,Settings s){
        for(String field:List.of(s.displayName(),s.bio(),s.signature(),s.province(),s.city(),s.area()))safe(field);
        check(s.province().matches("[\\p{L} ·-]*")&&s.city().matches("[\\p{L} ·-]*")&&!s.city().matches(".*[路街巷号栋室].*"));
        var interests=new LinkedHashSet<>(s.interests());
        if(!interests.isEmpty())check(sql.queryForObject("SELECT COUNT(DISTINCT name) FROM categories WHERE id IN (:cats) AND name IN (:names)",
                products.params().addValue("names",interests),Integer.class)==interests.size());
        lock(id);
        // A restricted account retains its privacy controls but cannot change public copy.
        if(!access.access(id).canCommunicate()){
            Settings old=mine(id).settings();
            if(!s.displayName().equals(old.displayName())||!s.bio().equals(old.bio())||!s.signature().equals(old.signature())
                    ||!s.city().equals(old.city()))throw new ApiException(ErrorCode.ACCOUNT_RESTRICTED);
        }
        db.update("UPDATE users SET display_name=? WHERE id=?",s.displayName().strip(),id);
        db.update("INSERT INTO community_profiles(user_id) VALUES (?) ON DUPLICATE KEY UPDATE user_id=user_id",id);
        db.update("""
            UPDATE community_profiles SET bio=?,signature=?,province=?,city=?,area=?,interests=?,preference=?,
            show_bio=?,show_city=?,show_signature=?,show_interests=?,show_following_count=?,show_fan_count=?,
            show_following=?,show_fans=?,notify_fans=?,notify_items=?,anonymous_reviews=?,public_reviews=? WHERE user_id=?
            """,s.bio().strip(),s.signature().strip(),s.province().strip(),s.city().strip(),s.area().strip(),String.join(",",interests),
            s.preference(),s.showBio(),s.showCity(),s.showSignature(),s.showInterests(),s.showFollowingCount(),s.showFanCount(),
            s.showFollowing(),s.showFans(),s.notifyFans(),s.notifyItems(),s.anonymousReviews(),s.publicReviews(),id);
        audit(id,"COMMUNITY_PROFILE_UPDATED",id,false);
        return mine(id);
    }
    public List<Identity> identities(long viewer,List<Long> requested){
        var args=products.params().addValue("ids",ids(requested)).addValue("me",viewer);
        return sql.query("""
            WITH items AS (SELECT p.seller_id,COUNT(*) qty,MAX(p.published_at) latest %s
               WHERE %s AND p.seller_id IN (:ids) GROUP BY p.seller_id)
            SELECT u.id,u.display_name,a.id avatar,IF(c.show_signature,c.signature,NULL) sig,i.qty,i.latest,
              f.active outgoing,g.active incoming,f.notify_items alerts,
              EXISTS(SELECT 1 FROM reservations r WHERE (r.buyer_id=u.id OR r.seller_id=u.id) AND r.status='COMPLETED') traded
            FROM users u LEFT JOIN community_profiles c ON c.user_id=u.id LEFT JOIN items i ON i.seller_id=u.id
            LEFT JOIN avatar_versions a ON a.user_id=u.id AND a.active_slot='APPROVED'
            LEFT JOIN user_follows f ON f.target_id=u.id AND f.follower_id=:me
            LEFT JOIN user_follows g ON g.follower_id=u.id AND g.target_id=:me
            WHERE u.id IN (:ids) AND %s
            """.formatted(FROM,publicRows(),ACTIVE),args,(r,n)->new Identity(r.getLong(1),r.getString(2),r.getObject("avatar",Long.class),
                r.getString("sig"),r.getLong("qty"),instant(r,"latest"),new Relation(r.getBoolean("outgoing"),
                r.getBoolean("incoming"),r.getBoolean("alerts")),r.getBoolean("traded")?List.of("初次成交"):List.of()));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PublicProfile profile(long viewer,long id){
        var user=identities(viewer,List.of(id)).stream().findFirst().orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
        return db.queryForObject("""
            SELECT u.created_at,IF(c.show_bio,c.bio,NULL) bio,IF(c.show_city,c.city,NULL) city,
              IF(c.show_interests,c.interests,NULL) interests,show_following_count,show_fan_count,show_following,show_fans
            FROM users u LEFT JOIN community_profiles c ON c.user_id=u.id WHERE u.id=?
            """,(r,n)->new PublicProfile(user,instant(r,"created_at"),r.getString("bio"),r.getString("city"),
            r.getString("interests")==null?null:words(r.getString("interests")),r.getBoolean(5)?count(id,false):null,
            r.getBoolean(6)?count(id,true):null,r.getBoolean(7),r.getBoolean(8)),id);
    }

    void lockPair(long a,long b){check(a!=b && b>0);lock(Math.min(a,b));lock(Math.max(a,b));}
    public Relation follow(long me,long target,boolean on){
        lockPair(me,target);
        if(!on){
            db.update("UPDATE user_follows SET active=0,notify_items=0 WHERE follower_id=? AND target_id=?",me,target);
        }else{
            active(target);active(me);
            if(db.queryForObject("SELECT COUNT(*) FROM chat_blocks WHERE (owner=? AND peer=?) OR (owner=? AND peer=?)",
                Integer.class,me,target,target,me)>0)throw new ApiException(ErrorCode.FORBIDDEN);
            int changed=db.update("""
                UPDATE user_follows SET active=1,followed_at=UTC_TIMESTAMP(3)
                WHERE follower_id=? AND target_id=? AND NOT active
                """,me,target);
            if(changed==0 && db.queryForObject("SELECT COUNT(*) FROM user_follows WHERE follower_id=? AND target_id=?",Integer.class,me,target)==0)
                changed=db.update("INSERT INTO user_follows VALUES (?,?,UTC_TIMESTAMP(3),1,0,NULL)",me,target);
            if(changed>0 && db.update("""
                UPDATE user_follows SET last_fan_notice=UTC_TIMESTAMP(3) WHERE follower_id=? AND target_id=?
                AND (last_fan_notice IS NULL OR last_fan_notice<=UTC_TIMESTAMP(3)-INTERVAL 24 HOUR)
                AND NOT EXISTS(SELECT 1 FROM community_profiles WHERE user_id=? AND NOT notify_fans)
                """,me,target,target)==1)
                notices.publishBusiness("USER",me,target,"NEW_FOLLOWER","有新的关注","有人关注了你，点击查看粉丝。","fan:"+ids.nextId());
        }
        return identities(me,List.of(target)).stream().findFirst().map(Identity::relation).orElse(new Relation(false,false,false));
    }
    public void remove(long me,List<Long> requested){
        var targets=ids(requested);check(!targets.contains(me));
        sql.update("UPDATE user_follows SET active=0,notify_items=0 WHERE follower_id=:me AND target_id IN (:ids)",
                Map.of("me",me,"ids",targets));
    }
    public void alerts(long me,long target,boolean enabled){
        lockPair(me,target);active(target);
        if(db.update("UPDATE user_follows SET notify_items=? WHERE follower_id=? AND target_id=? AND active",enabled,me,target)!=1)
            throw new ApiException(ErrorCode.NOT_FOUND);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PageResponse<Member> members(long viewer,long owner,boolean fans,String q,boolean mutual,boolean oldest,int page,int size){
        page(page,size);active(owner);
        if(viewer!=owner && db.queryForObject("SELECT COUNT(*) FROM community_profiles WHERE user_id=? AND "+
                (fans?"show_fans":"show_following"),Integer.class,owner)==0)throw new ApiException(ErrorCode.FORBIDDEN);
        String who=fans?"f.follower_id":"f.target_id", key=fans?"f.target_id":"f.follower_id";
        String where=" FROM user_follows f JOIN users u ON u.id="+who+" WHERE "+key+"=:id AND f.active AND "+ACTIVE
            +(mutual?" AND EXISTS(SELECT 1 FROM user_follows b WHERE b.follower_id=f.target_id AND b.target_id=f.follower_id AND b.active)":"")
            +" AND LOCATE(:q,u.display_name)>0";
        check(q.length()<=100);
        var args=Map.of("q",q.strip(),"id",owner,"size",size,"offset",page*size);
        long total=sql.queryForObject("SELECT COUNT(*)"+where,args,Long.class);
        var times=new LinkedHashMap<Long,Instant>();
        String order=oldest?" ASC":" DESC";
        sql.query("SELECT u.id,f.followed_at"+where+" ORDER BY f.followed_at"+order+",u.id"+order+" LIMIT :size OFFSET :offset",
            args,(org.springframework.jdbc.core.RowCallbackHandler)rs->times.put(rs.getLong(1),instant(rs,"followed_at")));
        var rows=new ArrayList<Member>();
        if(!times.isEmpty()){
            var map=new HashMap<Long,Identity>();
            identities(viewer,new ArrayList<>(times.keySet())).forEach(u->map.put(u.userId(),u));
            times.forEach((id,time)->rows.add(new Member(map.get(id),viewer==owner?time:null)));
        }
        return PageResponse.of(rows,page,size,total);
    }
    public PageResponse<Post> feed(long me,Long seller,String intent,int page,int size){
        page(page,size);check(Set.of("ALL","GIFT","SALE","EXCHANGE").contains(intent));
        var args=products.params().addValue("me",me).addValue("seller",seller).addValue("intent",intent)
                .addValue("size",size).addValue("offset",page*size);
        String where=FROM+" JOIN community_publications v ON v.product_id=p.id JOIN user_follows f ON f.target_id=p.seller_id"
            +" AND f.active AND f.follower_id=:me WHERE "+publicRows()+" AND (:seller IS NULL OR p.seller_id=:seller)"
            +" AND (:intent='ALL' OR p.intent_type=:intent) AND "+ACTIVE.replace("u.","s.");
        long total=sql.queryForObject("SELECT COUNT(*)"+where,args,Long.class);
        var posts=sql.query("SELECT p.id,p.seller_id,p.title,"+COVER+",p.price,p.intent_type,p.condition_code,p.location_text,v.published_at"
            +where.replace(" WHERE "+publicRows(),IMAGES+" WHERE "+publicRows())+" ORDER BY v.published_at DESC,p.id DESC LIMIT :size OFFSET :offset",args,
            (rs,n)->new Post(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getBigDecimal(5),rs.getString(6),
                    rs.getString(7),rs.getString(8),instant(rs,"published_at")));
        return PageResponse.of(posts,page,size,total);
    }
}
