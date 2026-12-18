package com.neighbortrade.module.chat;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import com.neighbortrade.security.jwt.JwtService;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.http.server.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.*;
import java.util.concurrent.*;
import java.net.URI;

@Configuration
@EnableWebSocket
public class ChatSocket extends TextWebSocketHandler implements WebSocketConfigurer, HandshakeInterceptor, SubProtocolCapable {
    record Ticket(long uid,String jwt,long deadline){}
    private final Map<String,Ticket> pending=new ConcurrentHashMap<>();
    private final Map<String,WebSocketSession> online=new ConcurrentHashMap<>();
    private final ThreadPoolExecutor pool=new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(512),new ThreadPoolExecutor.AbortPolicy());
    private final ChatStore s;
    private final JwtService jwt;
    @Value("${neighbortrade.tasks.enabled:true}") boolean enabled;
    public ChatSocket(ChatStore s,JwtService jwt){this.s=s;this.jwt=jwt;}
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry r){
        // The interceptor compares exact external authorities including non-default ports.
        r.addHandler(this,"/api/chat/socket").addInterceptors(this).setAllowedOrigins("*");
    }
    @Override public List<String> getSubProtocols(){return List.of("nt.v1");}
    synchronized String issue(AuthenticatedUser user,String bearer){
        long me=user.id();
        ChatStore.limit(pending.size()<1000 && pending.values().stream().filter(t->t.uid==me).count()<12);
        String key="t."+UUID.randomUUID();
        pending.put(key,new Ticket(me,bearer.substring(7),System.currentTimeMillis()+20000));
        return key;
    }
    static boolean origin(String value,String host){
        return host!=null && (("http://"+host).equals(value)||("https://"+host).equals(value));
    }
    Ticket consume(String key){
        var t=pending.remove(key);
        return t!=null && t.deadline>System.currentTimeMillis() && valid(t)?t:null;
    }
    private boolean valid(Ticket t){
        return jwt.parseUserId(t.jwt).filter(id->id==t.uid).isPresent() && s.access().loadActiveUser(t.uid).isPresent();
    }
    @Override public boolean beforeHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler h,Map<String,Object> attr){
        var headers=req.getHeaders();
        if(!origin(headers.getOrigin(),headers.getFirst("Host")))return false;
        var parts=headers.getFirst("Sec-WebSocket-Protocol");
        if(parts==null || !parts.matches("nt[.]v1, *t[.][0-9a-f-]{36}"))return false;
        Ticket ticket=consume(parts.split(",")[1].trim());
        if(ticket==null)return false;
        attr.put("auth",ticket);return true;
    }
    @Override public void afterHandshake(ServerHttpRequest req,ServerHttpResponse res,WebSocketHandler h,Exception ex){}
    private Ticket auth(WebSocketSession ws){return (Ticket)ws.getAttributes().get("auth");}
    private void touch(WebSocketSession ws){ws.getAttributes().put("last",System.currentTimeMillis());}
    @Override public synchronized void afterConnectionEstablished(WebSocketSession raw)throws Exception{
        if(auth(raw)==null || online.size()>=256 || online.values().stream().filter(x->auth(x).uid==auth(raw).uid).count()>=8){
            raw.close(CloseStatus.POLICY_VIOLATION);return;
        }
        raw.setTextMessageSizeLimit(64);raw.setBinaryMessageSizeLimit(64);
        var ws=new ConcurrentWebSocketSessionDecorator(raw,3000,32768);
        touch(ws);online.put(ws.getId(),ws);
        enqueue(ws,"{\"v\":1,\"type\":\"CONNECTION_READY\"}");
    }
    @Override protected void handleTextMessage(WebSocketSession raw,TextMessage msg){
        var ws=online.get(raw.getId());if(ws==null)return;
        if(!"ping".equals(msg.getPayload()) || System.currentTimeMillis()-(Long)ws.getAttributes().get("last")<1000 || !valid(auth(ws))){
            close(ws);return;
        }
        touch(ws);enqueue(ws,"{\"v\":1,\"type\":\"pong\"}");
    }
    @Override public void afterConnectionClosed(WebSocketSession ws,CloseStatus code){online.remove(ws.getId());}
    @Override public void handleTransportError(WebSocketSession ws,Throwable ex){close(ws);}
    private void close(WebSocketSession ws){
        online.remove(ws.getId());
        try{ws.close();}catch(Exception ignored){}
    }
    private void enqueue(WebSocketSession ws,String text){
        try{pool.execute(()->{
            try{if(ws.isOpen())ws.sendMessage(new TextMessage(text));}
            catch(Exception e){close(ws);}
        });}catch(RejectedExecutionException e){close(ws);}
    }
    @Scheduled(fixedDelay=5000)
    public void sweep(){
        long now=System.currentTimeMillis();
        pending.values().removeIf(t->t.deadline<=now);
        for(var ws:online.values())if(now-(Long)ws.getAttributes().get("last")>65000 || jwt.parseUserId(auth(ws).jwt).isEmpty())close(ws);
    }
    @org.springframework.transaction.event.TransactionalEventListener
    public void notice(com.neighbortrade.module.notification.repository.NotificationRepository.NoticeChange event){
        for(var ws:online.values())if(auth(ws).uid==event.recipient() && jwt.parseUserId(auth(ws).jwt).isPresent())
            enqueue(ws,s.encode(Map.of("type","NOTICES_CHANGED","v",1,"id",UUID.randomUUID().toString())));
    }
    @Scheduled(fixedDelay=150)
    public void drain(){
        if(!enabled)return;
        var rows=s.rows("SELECT id,recipient,event_type,thread_id,seq,created FROM chat_events ORDER BY created,id LIMIT 100");
        if(rows.isEmpty())return;
        for(var event:rows){
            long to=ChatStore.num(event,"recipient");
            var payload=new LinkedHashMap<String,Object>();
            payload.put("v",1);payload.put("id",event.get("id").toString());payload.put("type",event.get("event_type"));
            payload.put("threadId",Objects.toString(event.get("thread_id"),null));payload.put("seq",event.get("seq"));
            payload.put("time",event.get("created").toString());
            String data=s.encode(payload);
            for(var ws:online.values())if(auth(ws).uid==to){
                if(!valid(auth(ws))){close(ws);continue;}
                if("MESSAGE_READ".equals(event.get("event_type")) && s.count("""
                    SELECT COUNT(*) FROM chat_members h JOIN chat_settings p ON p.user_id=h.user_id
                    WHERE h.thread_id=? AND h.user_id<>? AND p.receipts=0
                    """,event.get("thread_id"),to)>0)continue;
                enqueue(ws,data);
            }
        }
        s.db().update("DELETE FROM chat_events WHERE id IN ("+String.join(",",Collections.nCopies(rows.size(),"?"))+")",
            rows.stream().map(x->x.get("id")).toArray());
    }
    @jakarta.annotation.PreDestroy public void shutdown(){online.values().forEach(this::close);pool.shutdownNow();}
}
