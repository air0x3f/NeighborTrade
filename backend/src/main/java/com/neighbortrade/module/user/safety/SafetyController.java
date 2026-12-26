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
@RequestMapping("/api")
@Transactional
public class SafetyController {
    private final AccountSecurity a;
    private final JdbcTemplate db;
    private final boolean capture;

    private final Path mailbox;

    @org.springframework.beans.factory.annotation.Autowired
    SafetyController(AccountSecurity a,@Value("${nt.isolated-mailbox:false}") boolean capture) {
        this(a,capture,Path.of("/tmp/nt-mail"));
    }

    SafetyController(AccountSecurity a,boolean capture,Path mailbox) {
        this.a=a; this.db=a.db; this.capture=capture; this.mailbox=mailbox;
    }

    record Command(String password,String next,String scope,String key,String email,String code) {}

    @GetMapping("/safety")
    public ApiResponse<?> center(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth,
                                  @RequestParam(defaultValue="0") int page) {
        require(page>=0 && page<10000,VALIDATION_ERROR);
        String key=a.jwt.sessionKey(auth);
        return ApiResponse.success(Map.of("sessions",db.queryForList("SELECT jti AS sessionKey,device,issued_at AS issued,expires_at AS expires,jti=? AS here,revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3) AS active FROM account_sessions WHERE user_id=? ORDER BY issued_at DESC,jti LIMIT 20 OFFSET ?",key,u.id(),20*page),
            "mail",capture,"verified",db.queryForObject("SELECT COUNT(*) FROM account_verified_emails v JOIN users u ON v.user_id=u.id AND u.email=v.email WHERE u.id=?",Integer.class,u.id())>0));
    }

    @PostMapping("/safety/reauth")
    public ApiResponse<?> reauthenticate(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth,@RequestBody Command c){
        a.verify(u.id(),auth,c.password);
        return ApiResponse.success(true);
    }

    @PostMapping("/safety/logout")
    public ApiResponse<?> logout(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth) {
        db.update("UPDATE account_sessions SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND jti=? AND revoked_at IS NULL",u.id(),a.jwt.sessionKey(auth));
        db.update("DELETE FROM ops_downloads WHERE actor=?",u.id());
        return ApiResponse.success(true);
    }

    @PostMapping("/safety/revoke")
    public ApiResponse<?> revoke(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth,@RequestBody Command c) {
        String key=a.verify(u.id(),auth,c.password);
        String condition=switch(Objects.toString(c.scope,"")){
            case "ALL" -> " AND ? IS NOT NULL";
            case "OTHERS" -> " AND jti<>?";
            case "ONE" -> " AND jti=?";
            default -> throw new ApiException(VALIDATION_ERROR);
        };
        int n=db.update("UPDATE account_sessions SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3)"+condition,u.id(),"ONE".equals(c.scope)?c.key:key);
        if(n>0)db.update("DELETE FROM ops_downloads WHERE actor=?",u.id());
        if(n>0)a.note(u.id(),u.id(),"SESSION_REVOKED","设备登录已撤销，请核对近期登录。");
        return ApiResponse.success(n);
    }

    @PostMapping("/safety/password")
    public ApiResponse<?> change(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth,@RequestBody Command c) {
        a.verify(u.id(),auth,c.password);
        require(!c.password.equals(c.next),VALIDATION_ERROR);
        a.replace(u.id(),c.next);
        return ApiResponse.success(true);
    }

    @PostMapping("/safety/verify")
    public ApiResponse<?> verify(@AuthenticationPrincipal AuthenticatedUser u,@RequestHeader("Authorization") String auth,@RequestBody Command c) {
        a.verify(u.id(),auth,c.password);
        String email=db.queryForObject("SELECT email FROM users WHERE id=?",String.class,u.id());
        require(email!=null && email.equalsIgnoreCase(c.email),VALIDATION_ERROR);
        if(c.code==null) issue(u.id(),email,"VERIFY");
        else {
            if(!consume(u.id(),email,"VERIFY",c.code))return ApiResponse.success(false);
            db.update("INSERT INTO account_verified_emails(user_id,email) VALUES(?,?) ON DUPLICATE KEY UPDATE verified_at=UTC_TIMESTAMP(3)",u.id(),email);
            a.note(u.id(),u.id(),"EMAIL_VERIFIED","已验证账号邮箱。");
        }
        return ApiResponse.success(true);
    }

    @PostMapping({"/recovery/request","/recovery/reset"})
    public ApiResponse<?> recover(@RequestBody Command c,jakarta.servlet.http.HttpServletRequest request) {
        require(capture,SERVICE_UNAVAILABLE);
        boolean reset=request.getRequestURI().endsWith("/reset");
        if(reset)PasswordPolicy.requireValid(c.next);
        var ids=db.queryForList("SELECT id FROM users WHERE email=? AND status<>'DEACTIVATED' FOR UPDATE",Long.class,c.email);
        if(!ids.isEmpty()){
            long id=ids.get(0);
            var mails=db.queryForList("SELECT email FROM account_verified_emails WHERE user_id=? AND email=? FOR UPDATE",String.class,id,c.email);
            if(!mails.isEmpty()){
                if(!reset)issue(id,mails.get(0),"RESET");
                else if(consume(id,mails.get(0),"RESET",c.code)){
                    a.replace(id,c.next);
                    return ApiResponse.success(true);
                }
            }
        }
        return ApiResponse.success(!reset);
    }

    private void issue(long id,String email,String purpose) {
        require(capture,SERVICE_UNAVAILABLE);
        if(db.queryForObject("SELECT COUNT(*) FROM account_challenges WHERE user_id=? AND purpose=? AND created_at>UTC_TIMESTAMP(3)-INTERVAL 1 MINUTE",Integer.class,id,purpose)>0)return;
        db.update("UPDATE account_challenges SET used_at=UTC_TIMESTAMP(3) WHERE user_id=? AND purpose=? AND used_at IS NULL",id,purpose);
        String code=UUID.randomUUID().toString().replace("-","");
        db.update("INSERT INTO account_challenges(digest,user_id,purpose,destination_hash,expires_at) VALUES(?,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 10 MINUTE)",digest(code),id,purpose,digest(email));
        // Only the local demo container mounts this private in-memory mail spool.
        try {
            Files.writeString(mailbox.resolve(purpose+"-"+id+"-"+UUID.randomUUID()+".eml"),
                    "To: "+email+"\r\nSubject: "+purpose+"\r\n\r\n"+code,StandardOpenOption.CREATE_NEW);
        } catch(java.io.IOException e) {throw new ApiException(SERVICE_UNAVAILABLE);}
    }

    private boolean consume(long id,String email,String purpose,String code) {
        require(capture,SERVICE_UNAVAILABLE);
        if(db.update("UPDATE account_challenges SET attempts=attempts+1 WHERE user_id=? AND purpose=? AND destination_hash=? AND attempts<5 AND used_at IS NULL AND expires_at>UTC_TIMESTAMP(3)",id,purpose,digest(email))!=1)return false;
        return db.update("UPDATE account_challenges SET used_at=UTC_TIMESTAMP(3) WHERE user_id=? AND purpose=? AND digest=? AND used_at IS NULL AND expires_at>UTC_TIMESTAMP(3)",id,purpose,digest(Objects.toString(code,"")))==1;
    }
}
