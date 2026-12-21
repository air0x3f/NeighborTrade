package com.neighbortrade.module.negotiation;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import static com.neighbortrade.module.negotiation.TradingStore.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class TradeReceiptService {
    private final TradingStore db;
    public TradeReceiptService(TradingStore db){this.db=db;}
    public record Event(LocalDateTime at,String label){}
    public record Line(long reservation,long product,String title,String intent,BigDecimal price,BigDecimal agreed,Long image){}
    public record Receipt(long id,String status,String type,String buyer,String seller,String source,
                          LocalDateTime created,LocalDateTime generated,String version,boolean accepted,Long deal,BigDecimal original,
                          BigDecimal amount,List<Line> lines,List<Event> events,List<Map<String,Object>> agreements,String deliveryMode,boolean deliveryUnknown){}
    private static String alias(String name){
        return name==null || name.isBlank()?"用户":name.substring(0,name.offsetByCodePoints(0,1))+"***";
    }
    private static void add(List<Event> events,Map<String,Object> row,String field,String label){
        if(row.get(field)!=null)events.add(new Event(time(row,field),label));
    }
    public Receipt get(AuthenticatedUser me,long leg){
        long root=id(db.one("""
            SELECT COALESCE(i.bundle_id,e.first_reservation_id,r.id) AS root FROM reservations r
            LEFT JOIN reservation_bundle_items i ON i.reservation_id=r.id
            LEFT JOIN exchange_proposals e ON e.first_reservation_id=r.id OR e.second_reservation_id=r.id OR e.id=(SELECT proposal_id FROM exchange_snapshots WHERE leg_id=r.id) WHERE r.id=?
            """,leg),"root");
        var head=db.one("""
            SELECT r.*,u.display_name AS buyer,v.display_name AS seller,e.second_reservation_id AS secondLeg,e.chain_id AS chain,
             e.created_at AS proposed,d.id AS deal,d.turn,d.original,d.latest,d.changed
            FROM reservations r JOIN users u ON u.id=r.buyer_id JOIN users v ON v.id=r.seller_id
            LEFT JOIN exchange_proposals e ON e.first_reservation_id=r.id LEFT JOIN negotiations d ON d.trade_id=r.id WHERE r.id=?
            """,root);
        allow(id(head,"buyer_id")==me.id() || id(head,"seller_id")==me.id() ||
            me.roles().contains("ADMIN") && db.count("SELECT COUNT(*) FROM dispute_cases WHERE reservation_id=? AND assigned_auditor_id=?",root,me.id())>0);
        boolean swap=head.get("secondLeg")!=null;
        Long deal=head.get("deal")==null?null:id(head,"deal");
        var lines=db.rows("""
            SELECT r.id,r.product_id,r.seller_id,s.title,s.intent_type,s.price,COALESCE(i.final_price,s.price) AS agreed,
             (SELECT id FROM reservation_snapshot_images im WHERE im.snapshot_id=s.id ORDER BY sort_order,id LIMIT 1) AS image
            FROM reservations r JOIN reservation_snapshots s ON s.reservation_id=r.id
            LEFT JOIN negotiation_items i ON i.trade_leg=r.id
            WHERE r.id=? OR r.id=? OR r.id IN(SELECT reservation_id FROM reservation_bundle_items WHERE bundle_id=?) OR r.id IN(SELECT s.leg_id FROM exchange_snapshots s JOIN exchange_proposals e ON e.id=s.proposal_id WHERE e.first_reservation_id=?)
            ORDER BY r.product_id
            """,root,head.get("secondLeg"),root,root).stream().map(r->new Line(id(r,"id"),id(r,"product_id"),
                (swap && head.get("chain")!=null?(id(r,"seller_id")==id(head,"buyer_id")?"提案方交付 · ":"接收方交付 · "):"")+r.get("title"),r.get("intent_type").toString(),(BigDecimal)r.get("price"),(BigDecimal)r.get("agreed"),
                r.get("image")==null?null:id(r,"image"))).toList();
        current(!lines.isEmpty());
        var original=lines.stream().map(Line::price).reduce(BigDecimal.ZERO,BigDecimal::add);
        var amount=lines.stream().map(Line::agreed).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(deal!=null)current(amount.compareTo((BigDecimal)head.get("latest"))==0 && original.compareTo((BigDecimal)head.get("original"))==0);
        String type=swap?(lines.size()>2?"多件换物":"一换一"):lines.size()>1?"组合交易":original.signum()==0?"赠送":"单件交易";
        String source=swap?"交换参考价":deal!=null?"第 "+head.get("turn")+" 轮议价":original.signum()==0?"赠送":"公开标价";
        var events=new ArrayList<Event>();
        if(deal!=null){
            for(var r:db.rows("SELECT * FROM offer_rounds WHERE deal_id=? ORDER BY turn",deal))
                add(events,r,"sent","第 "+r.get("turn")+" 轮"+(id(r,"author")==id(head,"buyer_id")?"买家报价":"卖家还价")+" ¥"+r.get("amount"));
        }
        for(var r:db.rows("SELECT joined_at FROM reservation_waitlist WHERE reservation_id=?",root))add(events,r,"joined_at","加入候补队列");
        add(events,head,"proposed","发起正式换物");
        add(events,head,"created_at",deal==null?"正式预约建立":"接受报价并建立交易");
        if(deal==null)add(events,head,"accepted_at","双方确认交易");
        var versions=db.rows("""
            SELECT version_no,trade_method,handover_at,status,created_at,confirmed_at,buyer_confirmed_at,seller_confirmed_at
            FROM trade_arrangements WHERE reservation_id=? ORDER BY version_no
            """,root);
        for(var v:versions){
            String label="交接约定第 "+v.get("version_no")+" 版";
            add(events,v,"created_at",label+"提出");add(events,v,"confirmed_at",label+"生效");
        }
        for(var proof:db.rows("SELECT presenter,consumed FROM meet_proofs WHERE reservation_id=? AND consumed IS NOT NULL",root))
            add(events,proof,"consumed",id(proof,"presenter")==id(head,"buyer_id")?"买方出示，卖方核销":"卖方出示，买方核销");
        for(var r:db.rows("""
           SELECT h.event_type,h.recorded_at,h.actor_id FROM trade_handover_events h
           JOIN trade_arrangements a ON a.id=h.arrangement_id WHERE a.reservation_id=? ORDER BY h.id
           """,root))add(events,r,"recorded_at",(id(head,"buyer_id")==id(r,"actor_id")?"买方":"卖方")+"交接记录 · "+r.get("event_type"));
        for(var r:db.rows("SELECT * FROM cancellation_requests WHERE reservation_id=? ORDER BY id",root)){
            add(events,r,"created_at","发起取消申请");add(events,r,"withdrawn_at","撤回取消");
            add(events,r,"escalated_at","转平台审查");add(events,r,"responded_at","处理取消 · "+r.get("status"));
        }
        for(var r:db.rows("SELECT opened_at,closed_at FROM dispute_cases WHERE reservation_id=? ORDER BY id",root)){
            add(events,r,"opened_at","提交争议");add(events,r,"closed_at","平台处理结束");
        }
        String status=head.get("status").toString();
        add(events,head,"closed_at",ReceiptPdf.status(status));
        if(db.count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?",root)>=2)
            add(events,db.one("SELECT MAX(created_at) AS reviewed FROM reviews WHERE reservation_id=?",root),"reviewed","双方已评价");
        events.sort(Comparator.comparing(Event::at));
        String version;
        try{
            byte[] hash=MessageDigest.getInstance("SHA-256").digest((root+"|"+status+"|"+lines+"|"+versions+"|"+events).getBytes(StandardCharsets.UTF_8));
            version=HexFormat.of().formatHex(hash).substring(0,24);
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        return new Receipt(root,status,type,alias((String)head.get("buyer")),alias((String)head.get("seller")),source,
                time(head,"created_at"),db.now(),version,head.get("accepted_at")!=null || deal!=null,deal,original,amount,lines,events,versions,(String)head.get("delivery_mode"),flag(head,"delivery_unknown"));
    }
}
