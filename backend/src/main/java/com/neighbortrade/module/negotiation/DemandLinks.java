package com.neighbortrade.module.negotiation;
import com.neighbortrade.common.contract.Delivery;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static com.neighbortrade.module.negotiation.TradingStore.*;

@Service
public class DemandLinks {
    private final TradingStore db;
    public DemandLinks(TradingStore db){this.db=db;}
    static final String EFFECTIVE="""
        FROM demand_replies x LEFT JOIN exchange_proposals e ON e.id=x.proposal_id
        LEFT JOIN reservations r ON r.id=COALESCE(x.trade_id,e.first_reservation_id)
        WHERE x.demand_id=? AND x.state='LINKED'
        """;
    int used(long demand){
        return (int)db.count("SELECT COUNT(*) "+EFFECTIVE+"""
            AND (r.status IN ('PENDING','ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW','COMPLETED')
              OR e.status='OFFERED' AND e.expires_at>UTC_TIMESTAMP(3))
            """,demand);
    }
    Map<String,Object> require(long reply,long owner,long product,long seller){
        long demand=id(db.one("SELECT demand_id FROM demand_replies WHERE id=?",reply),"demand_id");
        var d=db.one("SELECT * FROM demands WHERE id=? FOR UPDATE",demand);
        var r=db.one("SELECT * FROM demand_replies WHERE id=? FOR UPDATE",reply);
        allow(owner==id(d,"owner_id") && product==id(r,"product_id") && seller==id(r,"responder"));
        current("SENT".equals(r.get("state")) && "PUBLISHED".equals(d.get("state"))
                && id(d,"revision")==id(r,"revision") && db.now().isBefore(time(d,"expires"))
                && used(demand)<id(d,"quantity"));
        current(db.count("SELECT COUNT(*) FROM products WHERE id=? AND trade_version=?",product,r.get("product_version"))==1);
        if(d.get("offered_id")!=null)current(db.count("SELECT COUNT(*) FROM products WHERE id=? AND trade_version=?",d.get("offered_id"),d.get("offered_version"))==1);
        var modes=Delivery.any().and(d.get("delivery"));
        for(var p:db.rows("SELECT delivery_mode FROM products WHERE id IN (?,?)",product,d.get("offered_id")))
            modes=modes.and(p.get("delivery_mode"));
        return d;
    }
    void attach(long reply,Long trade,Long proposal){
        if(trade!=null){
            var pair=db.one("SELECT r.delivery_mode,d.delivery FROM reservations r JOIN demand_replies x ON x.id=? JOIN demands d ON d.id=x.demand_id WHERE r.id=?",reply,trade);
            var frozen=Delivery.any().and(pair.get("delivery_mode")).and(pair.get("delivery"));
            db.update("UPDATE reservations SET delivery_mode=? WHERE id=?",frozen.mode(),trade);
        }
        current(db.update("UPDATE demand_replies SET state='LINKED',trade_id=?,proposal_id=? WHERE id=? AND state='SENT'",trade,proposal,reply)==1);
    }
}
