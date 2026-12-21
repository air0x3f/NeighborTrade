package com.neighbortrade.module.negotiation;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.chat.CommerceCards;
import org.springframework.jdbc.core.JdbcTemplate;

@org.springframework.stereotype.Component
public class TradingStore {
    final JdbcTemplate jdbc;
    final SnowflakeIdGenerator ids;
    final AccountAccessService accounts;
    final NotificationOutboxService outbox;
    final CommerceCards cards;
    final ScheduledTaskRepository tasks;
    public TradingStore(JdbcTemplate jdbc,SnowflakeIdGenerator ids,AccountAccessService accounts,
                        NotificationOutboxService outbox,CommerceCards cards,ScheduledTaskRepository tasks){
        this.jdbc=jdbc;this.ids=ids;this.accounts=accounts;this.outbox=outbox;this.cards=cards;this.tasks=tasks;
    }
    long next(){return ids.nextId();}
    int update(String sql,Object...args){return jdbc.update(sql,args);}
    List<Map<String,Object>> rows(String sql,Object...args){return jdbc.queryForList(sql,args);}
    Map<String,Object> one(String sql,Object...args){
        return rows(sql,args).stream().findFirst().orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
    }
    long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    LocalDateTime now(){return jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)",LocalDateTime.class);}
    static long id(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    static boolean flag(Map<String,Object> row,String key){return Boolean.TRUE.equals(row.get(key))||"1".equals(String.valueOf(row.get(key)));}
    static LocalDateTime time(Map<String,Object> row,String key){
        return row.get(key) instanceof java.sql.Timestamp t?t.toLocalDateTime():(LocalDateTime)row.get(key);
    }
    static void check(boolean ok){if(!ok)throw new ApiException(ErrorCode.VALIDATION_ERROR);}
    static void allow(boolean ok){if(!ok)throw new ApiException(ErrorCode.FORBIDDEN);}
    static void current(boolean ok){if(!ok)throw new ApiException(ErrorCode.CONFLICT,"交易条件已变化，请刷新后重试");}
    static String text(String s,int max){
        if(s==null)return null;
        check(s.length()<=max);return s.strip();
    }
    AuthenticatedUser qualified(long user){
        var actor=accounts.loadActiveUser(user).orElseThrow(()->new ApiException(ErrorCode.ACCOUNT_RESTRICTED));
        accounts.requireCapability(actor,"TRADING");
        return actor;
    }
    void audit(String type,long subject,Long actor,String action,String summary){
        update("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES(?,?,?,?,?,?,?)",
            next(),actor==null?"SYSTEM":"USER",actor,action,type,subject,summary);
    }
    void task(String business,String name,long id,LocalDateTime at,String key){
        tasks.insert(next(),name,business,id,at,name+":"+id+":"+key);
    }
    void notify(String business,long id,long recipient,String type,String label,String key){
        outbox.publishBusiness(business,id,recipient,type,label,"请打开详情核对当前状态。",key+":"+recipient);
    }
    static final String AVAILABLE="""
        p.audit_status='APPROVED' AND p.listing_status='LISTED' AND u.status='ACTIVE' AND c.is_active=1
        AND NOT EXISTS(SELECT 1 FROM reservations rr WHERE rr.active_product_id=p.id)
        """;
    Map<String,Object> lock(long item){
        one("SELECT id FROM products WHERE id=? FOR UPDATE",item);
        return one("SELECT p.*,("+AVAILABLE+" AND "+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope()+") AS available FROM products p JOIN users u ON u.id=p.seller_id JOIN categories c ON c.id=p.category_id WHERE p.id=?",item);
    }
}
