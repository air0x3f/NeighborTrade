package com.neighbortrade.module.user.safety;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.user.validation.PasswordPolicy;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.security.jwt.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static com.neighbortrade.common.api.ErrorCode.*;

import static com.neighbortrade.module.user.safety.AccountSecurity.*;

@RestController
@Transactional
@RequestMapping("/api/safety")
public class PrivacyController {
    private final AccountSecurity a;
    private final JdbcTemplate db;
    private final ClosureService closures;
    PrivacyController(AccountSecurity a,ClosureService closures){
        this.a=a; db=a.db; this.closures=closures;
    }
    record Privacy(boolean search,boolean ai,boolean footprints,boolean preview,boolean receipts,long version){}
    record Confirm(String password){}

    private Map<String,Object> settings(long id){
        return db.queryForMap("""
            SELECT COALESCE(p.version,0) version,COALESCE(p.preferences->>'$.search','true')='true' search,
              COALESCE(p.preferences->>'$.ai','true')='true' ai, COALESCE(b.enabled,1) footprints,
              COALESCE(c.preview,0) preview,COALESCE(c.receipts,1) receipts,COALESCE(w.notify_me,0) matching
            FROM users u LEFT JOIN account_privacy p ON u.id=p.user_id
            LEFT JOIN browsing_preferences b ON u.id=b.user_id LEFT JOIN chat_settings c ON u.id=c.user_id
            LEFT JOIN swap_wishes w ON u.id=w.user_id WHERE u.id=?
            """,id);
    }

    @GetMapping("/privacy")
    public ApiResponse<?> privacy(@AuthenticationPrincipal AuthenticatedUser u){
        return ApiResponse.success(settings(u.id()));
    }

    @PostMapping("/privacy")
    public ApiResponse<?> save(@AuthenticationPrincipal AuthenticatedUser u,@RequestBody Privacy p){
        long id=u.id();
        a.lock(id);
        require(((Number)settings(id).get("version")).longValue()==p.version,CONFLICT);
        db.update("""
            INSERT INTO account_privacy(user_id,preferences) VALUES (?,?)
            ON DUPLICATE KEY UPDATE preferences=VALUES(preferences),version=version+1
            """,id,"{\"search\":"+p.search+",\"ai\":"+p.ai+"}");
        db.update("INSERT INTO browsing_preferences VALUES(?,?,UTC_TIMESTAMP(3)) ON DUPLICATE KEY UPDATE enabled=VALUES(enabled),updated_at=UTC_TIMESTAMP(3)",id,p.footprints);
        db.update("""
            INSERT INTO chat_settings VALUES(?,'ALL',0,1,?,0,?,JSON_ARRAY(),1)
            ON DUPLICATE KEY UPDATE preview=VALUES(preview),receipts=VALUES(receipts),version=version+1
            """,id,p.preview,p.receipts);
        db.update("INSERT INTO chat_events(id,recipient,event_type) VALUES(?,?,'PREFERENCES_CHANGED')",a.ids.nextId(),id);
        if(!p.search)db.update("DELETE FROM search_history WHERE user_id=?",id);
        if(!p.footprints)db.update("DELETE FROM product_footprints WHERE user_id=?",id);
        if(!p.receipts)db.update("DELETE e FROM chat_events e JOIN chat_members m ON e.thread_id=m.thread_id WHERE m.user_id=? AND e.recipient<>? AND e.event_type='MESSAGE_READ'",id,id);
        return ApiResponse.success(settings(id));
    }

    @PostMapping("/minimize")
    public ApiResponse<?> minimize(@AuthenticationPrincipal AuthenticatedUser u){
        long id=u.id(); a.lock(id);
        db.update("INSERT INTO community_profiles(user_id,notify_fans,notify_items) VALUES(?,0,0) ON DUPLICATE KEY UPDATE notify_fans=0,notify_items=0",id);
        db.update("UPDATE community_profiles SET show_bio=0,show_city=0,show_signature=0,show_interests=0,show_following_count=0,show_fan_count=0,show_following=0,show_fans=0,public_reviews=0,notify_fans=0,notify_items=0 WHERE user_id=?",id);
        db.update("UPDATE user_follows SET notify_items=0 WHERE follower_id=?",id);
        db.update("UPDATE swap_wishes SET notify_me=0,revision=revision+1 WHERE user_id=? AND notify_me",id);
        return ApiResponse.success(true);
    }

    @PostMapping("/export")
    public ApiResponse<?> export(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth,@RequestBody Confirm c){
        long id=u.id(); a.verify(id,auth,c.password);
        a.note(id,id,"PRIVACY_EXPORT","本人资料摘要已生成。");
        return ApiResponse.success(Map.of("privacy",settings(id),"account",db.queryForMap("""
            SELECT created_at,status,IF(email IS NULL,NULL,CONCAT(LEFT(email,1),'***')) AS email,
            IF(phone IS NULL,NULL,CONCAT('***',RIGHT(phone,2))) AS phone,
            (SELECT COUNT(*) FROM product_footprints WHERE user_id=u.id) AS footprints,
            (SELECT COUNT(*) FROM search_history WHERE user_id=u.id) AS searches
            FROM users u WHERE u.id=?
            """,id)));
    }

    @GetMapping("/closure")
    public ApiResponse<?> preview(@AuthenticationPrincipal AuthenticatedUser u){
        return ApiResponse.success(closures.preview(u.id()));
    }

    @PostMapping("/closure/{action}")
    public ApiResponse<?> close(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth,
                                @PathVariable String action,@RequestBody Confirm c){
        a.verify(u.id(),auth,c.password);
        return ApiResponse.success(closures.apply(u.id(),action));
    }
}
