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

@org.springframework.stereotype.Service
public class AccountSecurity {
    final JdbcTemplate db;
    final PasswordEncoder passwords;
    final JwtService jwt;
    final NotificationOutboxService notices;
    final SnowflakeIdGenerator ids;

    AccountSecurity(JdbcTemplate db, PasswordEncoder passwords, JwtService jwt,
                    NotificationOutboxService notices, SnowflakeIdGenerator ids) {
        this.db=db; this.passwords=passwords; this.jwt=jwt; this.notices=notices; this.ids=ids;
    }

    static void require(boolean condition, ErrorCode error) {
        if (!condition) throw new ApiException(error);
    }

    String lock(long user) {
        return db.queryForObject("SELECT password_hash FROM users WHERE id=? FOR UPDATE",String.class,user);
    }

    String verify(long user,String bearer,String password) {
        String hash=lock(user);
        String key=jwt.sessionKey(bearer);
        require(PasswordPolicy.violation(password).isEmpty() && passwords.matches(password,hash), FORBIDDEN);
        require(db.update("UPDATE account_sessions SET verified_at=UTC_TIMESTAMP(3) WHERE jti=? AND user_id=? AND revoked_at IS NULL AND expires_at>UTC_TIMESTAMP(3)",key,user)==1,UNAUTHORIZED);
        return key;
    }

    void replace(long user,String password) {
        PasswordPolicy.requireValid(password);
        db.update("UPDATE users SET password_hash=? WHERE id=?",passwords.encode(password),user);
        db.update("UPDATE account_sessions SET revoked_at=UTC_TIMESTAMP(3) WHERE user_id=? AND revoked_at IS NULL",user);
        db.update("DELETE FROM ops_downloads WHERE actor=?",user);
        db.update("UPDATE account_challenges SET used_at=UTC_TIMESTAMP(3) WHERE user_id=? AND used_at IS NULL",user);
        note(user,user,"PASSWORD_CHANGED","登录密码已更新，所有设备需要重新登录。");
    }

    void note(long actor,long user,String action,String message) {
        long id=ids.nextId();
        db.update("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES(?,'USER',?,?,'USER',?,?)",
                id,actor,action,user,message);
        notices.publishBusiness("USER",user,user,action,"账号安全",message,"safety:"+id);
    }

    static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
}
