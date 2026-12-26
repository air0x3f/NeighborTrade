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

@org.springframework.stereotype.Service
public class ClosureService {
    private final AccountSecurity a;
    private final JdbcTemplate db;
    private final String disposable;
    ClosureService(AccountSecurity a,@Value("${nt.disposable-login:}") String name,
                   @Value("${nt.isolated-mailbox:false}") boolean isolated) {
        this.a=a; db=a.db;
        disposable=isolated && name.matches("nt_disposable_[a-f0-9]{16}") ? name : "";
    }
    private boolean demo(long id){
        return !disposable.isEmpty() && db.queryForObject("SELECT COUNT(*) FROM users WHERE id=? AND username=? AND email=?",Integer.class,id,disposable,disposable+"@example.invalid")==1;
    }
    private void check(List<String> reasons,String reason,String sql,long id){
        if(Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS("+sql+")",Boolean.class,id,id))) reasons.add(reason);
    }
    List<String> blockers(long id){
        List<String> items=new ArrayList<>();
        check(items,"预约与交接","SELECT 1 FROM reservations WHERE (buyer_id=? OR seller_id=?) AND status IN ('PENDING','ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW')",id);
        check(items,"案件举证与救济","SELECT 1 FROM dispute_cases d JOIN reservations r ON d.reservation_id=r.id WHERE (buyer_id=? OR seller_id=?) AND d.status<>'CLOSED'",id);
        check(items,"待回应换物","SELECT 1 FROM exchange_proposals WHERE (proposer_id=? OR counterparty_id=?) AND status='OFFERED'",id);
        check(items,"议价","SELECT 1 FROM negotiations WHERE (buyer=? OR seller=?) AND state='ACTIVE'",id);
        check(items,"候补或公开商品","SELECT 1 FROM reservation_waitlist WHERE buyer_id=? AND status IN ('WAITING','OFFERED') UNION ALL SELECT 1 FROM products WHERE seller_id=? AND listing_status='LISTED'",id);
        check(items,"公开需求或处罚记录待复核","SELECT 1 FROM demands WHERE owner_id=? AND state='PUBLISHED' UNION ALL SELECT 1 FROM punishments WHERE user_id=?",id);
        check(items,"风险复核或历史资料保全","SELECT 1 FROM account_risk_cases WHERE user_id=? AND state IN ('OPEN','APPEALED') UNION ALL SELECT 1 FROM chat_members WHERE user_id=?",id);
        check(items,"历史交易或头像保留政策待确认","SELECT 1 FROM reservations WHERE buyer_id=? OR seller_id=?",id);
        check(items,"商品或头像保留政策待确认","SELECT 1 FROM products WHERE seller_id=? UNION ALL SELECT 1 FROM avatar_versions WHERE user_id=?",id);
        return items;
    }
    Map<String,Object> preview(long id){
        return Map.of("history",db.queryForList("SELECT state,requested_at,due_at,finished_at FROM account_closures WHERE user_id=? ORDER BY id DESC LIMIT 5",id),
            "blockers",blockers(id),"demo",demo(id),"cleanup",db.queryForMap("SELECT (SELECT COUNT(*) FROM search_history WHERE user_id=?) searches,(SELECT COUNT(*) FROM product_footprints WHERE user_id=?) footprints,(SELECT COUNT(*) FROM account_sessions WHERE user_id=?) sessions",id,id,id));
    }
    Map<String,Object> apply(long id,String action){
        var active=db.queryForList("SELECT id FROM account_closures WHERE active_owner=? FOR UPDATE",Long.class,id);
        if("request".equals(action)){
            if(active.isEmpty()){
                db.update("INSERT INTO account_closures(user_id,state,due_at) VALUES(?,'WAITING',TIMESTAMPADD(SECOND,?,UTC_TIMESTAMP(3)))",id,demo(id)?60:604800);
                a.note(id,id,"CLOSURE_REQUEST","已申请注销，等待期间可撤回，履约和救济入口保留。");
            }
        }else{
            require("withdraw".equals(action),VALIDATION_ERROR);
            if(!active.isEmpty()){
                db.update("UPDATE account_closures SET state='WITHDRAWN',finished_at=UTC_TIMESTAMP(3) WHERE active_owner=?",id);
                a.note(id,id,"CLOSURE_WITHDRAWN","已撤回注销。");
            }
        }
        return preview(id);
    }

    // The isolated worker only targets one explicitly named disposable fixture.
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=10000)
    @Transactional
    public void finish(){
        if(disposable.isEmpty())return;
        var ids=db.queryForList("SELECT id FROM users WHERE username=? FOR UPDATE",Long.class,disposable);
        if(ids.isEmpty() || !demo(ids.get(0)))return;
        long id=ids.get(0);
        var pending=db.queryForList("SELECT id FROM account_closures WHERE active_owner=? AND due_at<=UTC_TIMESTAMP(3) FOR UPDATE",Long.class,id);
        if(pending.isEmpty())return;
        long job=pending.get(0);
        boolean held=!blockers(id).isEmpty();
        db.update("""
            INSERT INTO account_cleanup_items(closure_id,resource_kind,state,attempts,finished_at)
            VALUES(?,'PRIVATE_ACCOUNT',?,1,IF(?,NULL,UTC_TIMESTAMP(3)))
            ON DUPLICATE KEY UPDATE state=VALUES(state),finished_at=VALUES(finished_at),attempts=attempts+1
            """,job,held?"HELD":"DONE",held);
        if(held){
            db.update("UPDATE account_closures SET state='BLOCKED' WHERE id=?",job);
            return;
        }
        for(String table:List.of("account_sessions","account_challenges","account_verified_emails","account_privacy","search_history","product_footprints","browsing_preferences","community_profiles","chat_settings","product_favorites"))
            db.update("DELETE FROM "+table+" WHERE user_id=?",id);
        db.update("DELETE FROM user_follows WHERE follower_id=? OR target_id=?",id,id);
        db.update("UPDATE users SET username=?,email=NULL,phone=?,display_name='已注销用户',bio=NULL,avatar_object_key=NULL,province_code=NULL,city_code=NULL,district_code=NULL,password_hash=?,status='DEACTIVATED' WHERE id=?",
            "closed_"+id,"closed_"+id,a.passwords.encode(UUID.randomUUID().toString()),id);
        db.update("UPDATE account_closures SET state='CLOSED',finished_at=UTC_TIMESTAMP(3) WHERE id=?",job);
    }
}
