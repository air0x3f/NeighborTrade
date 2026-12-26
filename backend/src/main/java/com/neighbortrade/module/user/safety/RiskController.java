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
@RequestMapping("/api/safety/risks")
@Transactional
public class RiskController {
    private final AccountSecurity a;
    private final JdbcTemplate db;
    RiskController(AccountSecurity a){ this.a=a; db=a.db; }

    record Decision(String action,String reason,String password){}
    static boolean allowed(String state,String action,boolean owner,boolean admin,boolean firstReviewer){
        if(owner)return "WARNED".equals(state) && "APPEALED".equals(action);
        if(!admin)return false;
        return switch(state){
            case "OPEN" -> Set.of("WARNED","REVERSED").contains(action);
            case "APPEALED" -> !firstReviewer && Set.of("REVERSED","UPHELD").contains(action);
            default -> false;
        };
    }

    @GetMapping
    public ApiResponse<?> list(@AuthenticationPrincipal AuthenticatedUser u,@RequestParam(defaultValue="false") boolean queue,
                              @RequestParam(defaultValue="0") int page){
        require(page>=0 && page<10000,VALIDATION_ERROR);
        require(!queue || u.roles().contains("ADMIN"),FORBIDDEN);
        String filter=queue?"user_id<>? AND state IN ('OPEN','APPEALED') AND expires_at>UTC_TIMESTAMP(3)":"user_id=?";
        return ApiResponse.success(db.queryForList("""
            SELECT id,signal_code,state,created_at,expires_at,expires_at>UTC_TIMESTAMP(3) live,
            IFNULL(reviewer=?,0) AS previousReviewer,
            (SELECT reason FROM account_risk_reviews r WHERE r.case_id=c.id ORDER BY seq DESC LIMIT 1) AS reason
            FROM account_risk_cases c WHERE
            """+filter+" ORDER BY id DESC LIMIT 20 OFFSET ?",u.id(),u.id(),20*page));
    }

    @PostMapping("/check")
    public ApiResponse<?> check(@AuthenticationPrincipal AuthenticatedUser u){
        long id=u.id(); a.lock(id);
        int n=0;
        n+=signal(id,"重复发布","SELECT MAX(id) FROM products WHERE seller_id=? AND created_at>UTC_TIMESTAMP()-INTERVAL 1 HOUR GROUP BY title HAVING COUNT(*)>=3 LIMIT 1");
        n+=signal(id,"低价请核实","SELECT MAX(id) FROM products WHERE seller_id=? AND created_at>UTC_TIMESTAMP()-INTERVAL 1 DAY AND price>0 AND price<1 AND intent_type='SALE'");
        n+=signal(id,"短时密集消息","SELECT MAX(seq) FROM chat_messages WHERE author=? AND sent>UTC_TIMESTAMP()-INTERVAL 1 MINUTE AND recalled IS NULL GROUP BY thread_id HAVING COUNT(*)>=15 LIMIT 1");
        n+=signal(id,"站外引导提示","SELECT MAX(seq) FROM chat_messages WHERE author=? AND sent>UTC_TIMESTAMP()-INTERVAL 1 HOUR AND recalled IS NULL AND (body LIKE '%站外转账%' OR body LIKE '%私下付款%')");
        n+=signal(id,"频繁无效议价","SELECT MAX(id) FROM negotiations WHERE buyer=? AND created>UTC_TIMESTAMP()-INTERVAL 1 HOUR AND state IN ('INVALIDATED','REJECTED') HAVING COUNT(*)>=5");
        return ApiResponse.success(n);
    }

    private int signal(long user,String rule,String sql){
        var values=db.queryForList(sql,String.class,user);
        if(values.isEmpty() || values.get(0)==null)return 0;
        String key=digest(user+"|"+rule+"|"+values.get(0));
        if(db.queryForObject("SELECT COUNT(*) FROM account_risk_cases WHERE event_key=?",Integer.class,key)>0)return 0;
        db.update("INSERT INTO account_risk_cases(user_id,signal_code,event_key,state,expires_at) VALUES(?,?,?,'OPEN',UTC_TIMESTAMP(3)+INTERVAL 7 DAY)",user,rule,key);
        a.note(user,user,"RISK_OPEN",rule+"。仅作提醒，不影响交易权限，可在安全中心查看。");
        return 1;
    }

    @PostMapping("/{id}")
    public ApiResponse<?> review(@PathVariable long id,@AuthenticationPrincipal AuthenticatedUser u,
                                @RequestHeader("Authorization")String auth,@RequestBody Decision d){
        require(d.reason!=null && !d.reason.isBlank() && d.reason.length()<=300 && d.action!=null,VALIDATION_ERROR);
        a.verify(u.id(),auth,d.password);
        var rows=db.queryForList("SELECT user_id,state,IFNULL(reviewer=?,0) prior_actor FROM account_risk_cases WHERE id=? AND expires_at>UTC_TIMESTAMP(3) FOR UPDATE",u.id(),id);
        require(!rows.isEmpty(),NOT_FOUND);
        var row=rows.get(0);
        long owner=((Number)row.get("user_id")).longValue();
        String state=row.get("state").toString();
        require(allowed(state,d.action,u.id()==owner,u.roles().contains("ADMIN"),((Number)row.get("prior_actor")).intValue()!=0),FORBIDDEN);
        db.update("UPDATE account_risk_cases SET state=?,reviewer=COALESCE(reviewer,?) WHERE id=?",d.action,u.id(),id);
        int seq=switch(state){case "OPEN"->1; case "WARNED"->2; default->3;};
        db.update("INSERT INTO account_risk_reviews(case_id,seq,actor,decision,reason) VALUES(?,?,?,?,?)",id,seq,u.id(),d.action,d.reason.strip());
        a.note(u.id(),owner,"RISK_"+d.action,"风险复核进度已更新，请在安全中心查看。");
        return ApiResponse.success(true);
    }
}
