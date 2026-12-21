package com.neighbortrade.module.chat;

import com.neighbortrade.common.api.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import com.neighbortrade.module.notification.service.NotificationOutboxService.Published;
import org.springframework.transaction.event.*;
import static com.neighbortrade.module.chat.ChatStore.*;

@Service
public class TradeTimeline {
    final ChatStore s;
    final ChatMessages messages;
    public TradeTimeline(ChatStore s,ChatMessages messages){this.s=s;this.messages=messages;}

    // Resolve grouping after the bundle legs have been associated, before commit.
    @TransactionalEventListener(phase=TransactionPhase.BEFORE_COMMIT)
    public void project(Published e){
        if(e.id()==null || e.type()==null)return;
        String query=switch(e.business()){
            case "RESERVATION" -> "SELECT buyer_id x,seller_id y,id trade,product_id product FROM reservations WHERE id=?";
            case "TRADE_ARRANGEMENT" -> "SELECT buyer_id x,seller_id y,r.id trade,product_id product FROM trade_arrangements v JOIN reservations r ON r.id=v.reservation_id WHERE v.id=?";
            case "CANCELLATION_REQUEST" -> "SELECT buyer_id x,seller_id y,r.id trade,product_id product FROM cancellation_requests v JOIN reservations r ON r.id=v.reservation_id WHERE v.id=?";
            case "EXCHANGE" -> "SELECT proposer_id x,counterparty_id y,first_reservation_id trade,target_product_id product FROM exchange_proposals WHERE id=?";
            default -> null;
        };
        if(query==null || !e.type().matches("(RESERVATION|EXCHANGE|CANCELLATION|TRADE_ARRANGEMENT)_[A-Z_]+"))return;
        var rows=s.rows(query,e.id());if(rows.isEmpty())return;
        var r=rows.get(0);
        long x=num(r,"x"),y=num(r,"y");
        if(s.thread(x,y,false)==null)return;
        Long trade=r.get("trade")==null?null:num(r,"trade");
        String type=e.type();
        if(trade!=null){
            var legs=s.rows("SELECT bundle_id FROM reservation_bundle_items WHERE reservation_id=?",trade);
            if(!legs.isEmpty()){
                if(num(legs.get(0),"bundle_id")!=trade)return;
                type="BUNDLE_"+type;
            }
            if(s.count("SELECT COUNT(*) FROM exchange_proposals WHERE second_reservation_id=?",trade)>0)return;
        }
        for(long member:new long[]{Math.min(x,y),Math.max(x,y)})s.one("SELECT id FROM users WHERE id=? FOR SHARE",member);
        long thread=s.thread(x,y,true);
        String key="sys-"+s.hash(List.of(e.business(),e.id(),type,
            type.endsWith("COMPLETION_REQUESTED")?e.key():""));
        if(!s.rows("SELECT id FROM chat_messages WHERE thread_id=? AND client_key=? FOR UPDATE",thread,key).isEmpty())return;
        if("EXCHANGE".equals(e.business())){
            var parts=s.rows("SELECT side,COUNT(*) qty FROM exchange_snapshots WHERE proposal_id=? GROUP BY side ORDER BY side",e.id());
            if(parts.size()==2)type+=":"+e.id()+":"+num(parts.get(0),"qty")+":"+num(parts.get(1),"qty");
        }
        long seq=messages.advance(thread,false);
        s.db().update("""
            INSERT INTO chat_messages(id,thread_id,seq,client_key,fingerprint,kind,body,product_id,trade_id)
            VALUES(?,?,?,?,?,'SYSTEM',?,?,?)
            """,s.next(),thread,seq,key,key.substring(4),type,r.get("product"),trade);
        s.both(x,y,"CONVERSATION_UPDATED",thread,seq);
    }
}
