package com.neighbortrade.module.chat;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Shared lock order: sorted users for contact changes, then thread, then individual messages. */
@Service
public class ChatStore {
    final JdbcTemplate db;
    final SnowflakeIdGenerator ids;
    final ObjectMapper json;
    final AccountAccessService access;
    public ChatStore(JdbcTemplate db,SnowflakeIdGenerator ids,ObjectMapper json,AccountAccessService access) {
        this.db=db;this.ids=ids;this.json=json;this.access=access;
    }
    JdbcTemplate db(){return db;}
    AccountAccessService access(){return access;}
    ObjectMapper json(){return json;}
    long next(){return ids.nextId();}
    List<Map<String,Object>> rows(String sql,Object... args){return db.queryForList(sql,args);}
    Map<String,Object> one(String sql,Object... args){
        var list=rows(sql,args);
        if(list.isEmpty())throw new ApiException(ErrorCode.NOT_FOUND);
        return list.get(0);
    }
    long count(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
    static long num(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    static void require(boolean ok){if(!ok)throw new ApiException(ErrorCode.VALIDATION_ERROR);}
    static void allow(boolean ok){if(!ok)throw new ApiException(ErrorCode.FORBIDDEN);}
    static void limit(boolean ok){if(!ok)throw new ApiException(ErrorCode.RATE_LIMITED);}
    static void conflict(boolean ok){if(!ok)throw new ApiException(ErrorCode.CONFLICT);}
    static String text(String s,int max){
        require(s!=null && !s.matches("(?U)^[\\s\\p{Cf}]*$") && s.codePointCount(0,s.length())<=max &&
            StandardCharsets.UTF_8.newEncoder().canEncode(s) && s.indexOf(0)<0);return s.strip();
    }
    static String sha(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    String encode(Object data){
        try{return json.writeValueAsString(data);}catch(Exception e){throw new IllegalStateException(e);}
    }
    String hash(Object item){return sha(encode(item).getBytes(StandardCharsets.UTF_8));}
    void pair(long me,long peer){
        require(peer>0 && me!=peer);
        for(long id:new long[]{Math.min(me,peer),Math.max(me,peer)})one("SELECT id FROM users WHERE id=? FOR UPDATE",id);
    }
    Long thread(long me,long peer,boolean lock){
        var list=db.queryForList("SELECT id FROM chat_threads WHERE a=? AND b=?"+(lock?" FOR UPDATE":""),Long.class,Math.min(me,peer),Math.max(me,peer));
        return list.isEmpty()?null:list.get(0);
    }
    long ensure(long me,long peer){
        Long id=thread(me,peer,true);
        if(id!=null)return id;
        id=next();
        db.update("INSERT INTO chat_threads(id,a,b) VALUES(?,?,?)",id,Math.min(me,peer),Math.max(me,peer));
        db.update("INSERT INTO chat_members(thread_id,user_id) VALUES (?,?),(?,?)",id,me,id,peer);
        return id;
    }
    void emit(long recipient,String type,Long thread,Long seq){
        db.update("INSERT INTO chat_events(id,recipient,event_type,thread_id,seq) VALUES(?,?,?,?,?)",next(),recipient,type,thread,seq);
    }
    void both(long me,long peer,String type,long thread,long seq){
        emit(me,type,thread,seq);emit(peer,type,thread,seq);
    }
    record Preferences(String audience,boolean images,boolean alerts,boolean preview,boolean sound,
                       boolean receipts,List<String> phrases,int version){}
    Preferences settings(long user){
        var list=db.query("SELECT * FROM chat_settings WHERE user_id=?",(r,i)->{
            try{return new Preferences(r.getString("audience"),r.getBoolean("images"),r.getBoolean("alerts"),
                r.getBoolean("preview"),r.getBoolean("sound"),r.getBoolean("receipts"),
                List.of(json.readValue(r.getString("phrases"),String[].class)),r.getInt("version"));}
            catch(java.io.IOException e){throw new IllegalStateException(e);}
        },user);
        return list.isEmpty()?new Preferences("ALL",false,true,false,false,true,List.of(),0):list.get(0);
    }
    boolean blocked(long me,long peer){
        return count("SELECT COUNT(*) FROM chat_blocks WHERE (owner=? AND peer=?) OR (owner=? AND peer=?)",me,peer,peer,me)>0;
    }
    boolean follows(long who,long whom){
        return count("SELECT COUNT(*) FROM user_follows WHERE follower_id=? AND target_id=? AND active",who,whom)>0;
    }
    static final String PARTIES=" ((buyer_id=? AND seller_id=?) OR (seller_id=? AND buyer_id=?)) ";
    boolean permitted(long me,long peer,boolean image){
        if(me==peer || blocked(me,peer) || count("SELECT COUNT(*) FROM users WHERE id=? AND status='ACTIVE'",peer)==0 ||
            !access.access(peer).canCommunicate())return false;
        var p=settings(peer);
        boolean known=follows(peer,me);
        boolean trade=count("SELECT EXISTS(SELECT 1 FROM reservations WHERE "+PARTIES+
            " AND status IN ('ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW','COMPLETED'))",me,peer,me,peer)>0;
        if(image && !known && !trade && !p.images && count("""
            SELECT EXISTS(SELECT 1 FROM chat_threads t JOIN chat_messages m ON t.id=m.thread_id
            WHERE t.a=? AND t.b=? AND m.author=? AND m.recalled IS NULL)
            """,Math.min(me,peer),Math.max(me,peer),peer)==0)return false;
        return switch(p.audience){
            case "FOLLOWING" -> known;
            case "MUTUAL" -> known && follows(me,peer);
            case "TRADE" -> trade;
            default -> true;
        };
    }
    boolean can(long me,long peer,boolean image){
        return access.access(me).canCommunicate() && permitted(me,peer,image);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void save(long me,Preferences p){
        require(p.audience!=null && Set.of("ALL","FOLLOWING","MUTUAL","TRADE").contains(p.audience)
            && p.phrases!=null && p.phrases.size()<=20);
        p.phrases.forEach(v->text(v,150));
        one("SELECT id FROM users WHERE id=? FOR UPDATE",me);
        conflict(settings(me).version==p.version);
        db.update("""
            INSERT INTO chat_settings VALUES (?,?,?,?,?,?,?,?,?)
            ON DUPLICATE KEY UPDATE audience=VALUES(audience), images=VALUES(images), alerts=VALUES(alerts),
            preview=VALUES(preview), sound=VALUES(sound), receipts=VALUES(receipts), phrases=VALUES(phrases),version=VALUES(version)
            """,me,p.audience,p.images,p.alerts,p.preview,p.sound,p.receipts,encode(p.phrases),p.version+1);
        emit(me,"PREFERENCES_CHANGED",null,null);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void block(long me,long peer,boolean on){
        pair(me,peer);
        if(on){
            db.update("INSERT INTO chat_blocks(owner,peer) VALUES (?,?) ON DUPLICATE KEY UPDATE owner=owner",me,peer);
            db.update("UPDATE user_follows SET active=0,notify_items=0 WHERE (follower_id=? AND target_id=?) OR (follower_id=? AND target_id=?)",me,peer,peer,me);
        }else db.update("DELETE FROM chat_blocks WHERE owner=? AND peer=?",me,peer);
        Long conversation=thread(me,peer,false);
        if(conversation!=null)emit(peer,"CONVERSATION_UPDATED",conversation,null);
        emit(me,"PREFERENCES_CHANGED",null,null);
    }
    @Transactional
    public void flags(long me,long peer,String flag,boolean on){
        pair(me,peer);
        require(Set.of("pinned","muted","hidden").contains(flag));
        Long id=thread(me,peer,true);allow(id!=null);
        db.update("UPDATE chat_members SET "+flag+"=? WHERE user_id=? AND thread_id=?",on,me,id);
        emit(me,"CONVERSATION_UPDATED",id,null);
    }
    List<Map<String,Object>> blocks(long user){
        return rows("SELECT peer AS peerId,since FROM chat_blocks WHERE owner=? ORDER BY since DESC",user);
    }
    List<Cursor> unreadCursors(long user){
        return db.query("""
            SELECT IF(t.a=h.user_id,t.b,t.a),t.last_seq FROM chat_members h JOIN chat_threads t ON h.thread_id=t.id
            WHERE h.user_id=? AND h.read_seq<t.last_seq
            """,(rs,n)->new ChatStore.Cursor(rs.getLong(1),rs.getLong(2),true),user);
    }
    record Cursor(long peer,long seq,boolean read){}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void mark(long me,List<Cursor> cursors){
        require(cursors!=null && cursors.size()<=100 && cursors.stream().noneMatch(Objects::isNull));
        var members=new TreeSet<Long>();
        members.add(me);
        cursors.forEach(c->members.add(c.peer));
        for(long id:members)one("SELECT id FROM users WHERE id=? FOR SHARE",id);
        for(Cursor c:cursors.stream().sorted(Comparator.comparingLong(Cursor::peer)).toList()){
            var id=thread(me,c.peer,false);allow(id!=null);
            require(c.seq>=0 && c.seq<=count("SELECT last_seq FROM chat_threads WHERE id=?",id));
            int result=db.update("""
                UPDATE chat_members SET delivered=GREATEST(delivered,?),read_seq=GREATEST(read_seq,?)
                WHERE user_id=? AND thread_id=? AND (delivered<? OR read_seq<?)
                """,c.seq,c.read?c.seq:0,me,id,c.seq,c.read?c.seq:0);
            if(result>0){
                emit(me,"UNREAD_CHANGED",id,c.seq);
                if(!c.read || settings(me).receipts)emit(c.peer,c.read?"MESSAGE_READ":"MESSAGE_DELIVERED",id,c.seq);
            }
        }
    }
}
