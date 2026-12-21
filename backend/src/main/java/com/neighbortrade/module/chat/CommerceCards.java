package com.neighbortrade.module.chat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;

@Service
@Transactional(propagation=Propagation.MANDATORY)
public class CommerceCards {
    private final ChatStore store;
    private final ChatMessages messages;
    public CommerceCards(ChatStore store,ChatMessages messages){this.store=store;this.messages=messages;}

    @org.springframework.context.event.EventListener
    public void verified(com.neighbortrade.common.contract.MeetVerified e) {
        project(e.buyer(),e.seller(),e.key(),"面交已核销，仍须双方确认完成",null,null,null,e.root(),null);
    }

    public void participants(long sender,long peer,boolean communicate){
        store.pair(sender,peer);
        if(communicate && !store.can(sender,peer,false))throw new ApiException(ErrorCode.FORBIDDEN);
    }

    public void project(long buyer,long seller,String key,String kind,Long deal,Integer turn,Long product,Long trade,Long demand){
        long thread=store.ensure(buyer,seller);
        if(store.count("SELECT COUNT(*) FROM chat_messages WHERE thread_id=? AND client_key=?",thread,key)>0)return;
        long seq=messages.advance(thread,false);
        store.db().update("""
            INSERT INTO chat_messages(id,thread_id,seq,client_key,fingerprint,kind,body,deal_id,deal_turn,product_id,trade_id,demand_id)
            VALUES(?,?,?,?,?,'SYSTEM',?,?,?,?,?,?)
            """,store.next(),thread,seq,key,store.hash(key),kind,deal,turn,product,trade,demand);
        store.both(buyer,seller,"CONVERSATION_UPDATED",thread,seq);
    }
}
