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

import com.neighbortrade.module.reservation.service.*;
import com.neighbortrade.module.notification.service.BusinessTaskHandler;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.nio.charset.StandardCharsets;
import static com.neighbortrade.module.negotiation.TradingStore.*;

@Service
public class NegotiationService implements BusinessTaskHandler {
    private final TradingStore db;
    private final ReservationService reservations;
    private final WaitlistService priority;
    private final TransactionTemplate tx;
    private final DemandLinks links;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final Map<Long,java.util.Deque<Long>> attempts=new LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Long,java.util.Deque<Long>> entry){return size()>4096;}
    };
    public NegotiationService(TradingStore db,ReservationService reservations,WaitlistService priority,DemandLinks links,
                              PlatformTransactionManager manager,com.fasterxml.jackson.databind.ObjectMapper json){
        this.db=db;this.reservations=reservations;this.priority=priority;this.links=links;this.json=json;
        tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public record Command(UUID request,List<Long> products,List<Long> versions,Long replyId,int revision,int turn,
                          String action,BigDecimal amount,Integer minutes,String note){}
    private String fingerprint(Long deal,Command cmd){
        try {
            byte[] data=json.writeValueAsBytes(Arrays.asList(deal,cmd));
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
        } catch(Exception ex){throw new IllegalStateException(ex);}
    }
    // Counts rejected probes too. Local to this single application instance.
    private synchronized void rate(long user){
        long now=System.nanoTime();
        var q=attempts.computeIfAbsent(user,k->new ArrayDeque<>());
        while(!q.isEmpty() && now-q.getFirst()>60_000_000_000L)q.removeFirst();
        if(q.size()>=20)throw new ApiException(ErrorCode.RATE_LIMITED);
        q.addLast(now);
    }
    private Long replay(long actor,Command cmd,String hash){
        var seen=db.rows("SELECT deal_id,fingerprint FROM offer_commands WHERE actor=? AND request_id=?",actor,cmd.request.toString());
        if(seen.isEmpty())return null;
        if(!hash.equals(seen.get(0).get("fingerprint")))throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);
        return id(seen.get(0),"deal_id");
    }
    public Map<String,Object> command(long actor,Long deal,Command cmd){
        check(cmd!=null && cmd.action!=null && cmd.request!=null);
        String hash=fingerprint(deal,cmd);
        Long old=replay(actor,cmd,hash);
        if(old!=null)return detail(actor,old);
        if(deal==null || cmd.action.equals("COUNTER"))rate(actor);
        Long result=ReservationTransactionRetry.execute(()->tx.execute(status->mutate(actor,deal,cmd,hash)));
        if(result==null)throw new ApiException(ErrorCode.CONFLICT,"报价已失效或已过期");
        return detail(actor,result);
    }
    private List<Long> items(long deal){
        return db.jdbc.queryForList("SELECT product_id FROM negotiation_items WHERE deal_id=? ORDER BY product_id",Long.class,deal);
    }
    private Long mutate(long actor,Long deal,Command cmd,String hash){
        boolean first=deal==null;
        if(first)check(cmd.action.equals("OPEN") && cmd.products!=null && cmd.products.size()>=1 && cmd.products.size()<=5
                && cmd.products.stream().allMatch(Objects::nonNull) && cmd.versions!=null && cmd.versions.size()==cmd.products.size());
        var ordered=first?List.copyOf(new TreeSet<>(cmd.products)):items(deal);
        if(first)check(ordered.size()==cmd.products.size());
        if(ordered.isEmpty())throw new ApiException(ErrorCode.NOT_FOUND);
        var rows=ordered.stream().map(db::lock).toList();
        long seller=id(rows.get(0),"seller_id");
        long buyer=first?actor:id(db.one("SELECT buyer FROM negotiations WHERE id=?",deal),"buyer");
        allow(actor==buyer || actor==seller);
        check(buyer!=seller);
        long peer=actor==buyer?seller:buyer;
        db.cards.participants(actor,peer,false);
        Long old=replay(actor,cmd,hash);
        if(old!=null)return old;
        String key=ordered.toString().replace(" ","");
        LocalDateTime now=db.now();
        Map<String,Object> session=null;
        if(!first){
            session=locked(deal);
            current("ACTIVE".equals(session.get("state")) && cmd.turn==id(session,"turn") && cmd.revision==id(session,"revision"));
            if(expireOrInvalidate(session))return null;
            switch(cmd.action){
                case "REJECT","ACCEPT","COUNTER" -> allow(actor==id(session,"recipient"));
                case "WITHDRAW" -> allow(actor!=id(session,"recipient"));
                case "CLOSE" -> {}
                default -> throw new ApiException(ErrorCode.VALIDATION_ERROR);
            }
        } else {
            current(db.count("SELECT COUNT(*) FROM negotiations WHERE buyer=? AND active_set=?",buyer,key)==0);
            if(db.count("SELECT COUNT(*) FROM negotiations WHERE buyer=? AND products_key=? AND created>DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 MINUTE)",buyer,key)>=3)
                throw new ApiException(ErrorCode.RATE_LIMITED);
            deal=db.next();
        }
        String action=cmd.action;
        int turn=first?1:cmd.turn;
        String note=text(cmd.note,240);
        if(Set.of("REJECT","WITHDRAW","CLOSE").contains(action)){
            finish(session,switch(action){case "REJECT"->"REJECTED";case "WITHDRAW"->"WITHDRAWN";default->"CLOSED";},actor,note,null);
        }else{
            db.cards.participants(actor,peer,true);
            var principal=db.qualified(buyer);db.qualified(seller);
            var modes=Delivery.any();
            var lines=new ArrayList<PriceAllocation.Line>();
            for(var p:rows){
                long product=id(p,"id");
                if(first)current(Objects.equals(cmd.versions.get(cmd.products.indexOf(product)),id(p,"trade_version")));
                current(flag(p,"available") && id(p,"seller_id")==seller && !"EXCHANGE".equals(p.get("intent_type")));
                modes=modes.and(p.get("delivery_mode"));
                priority.requirePriority(product,buyer,null);
                var price=(BigDecimal)p.get("price");
                boolean flexible=flag(p,"negotiable") && (rows.size()==1 || flag(p,"bundle_offer"));
                var floor=flexible?Objects.requireNonNullElse((BigDecimal)p.get("min_offer"),new BigDecimal("0.01")):price;
                lines.add(new PriceAllocation.Line(product,price,floor));
            }
            BigDecimal gross=lines.stream().map(PriceAllocation.Line::price).reduce(BigDecimal.ZERO,BigDecimal::add);
            Long reply=first?cmd.replyId:session.get("reply_id")==null?null:Long.valueOf(id(session,"reply_id"));
            if(reply!=null){
                check(rows.size()==1);current("BUY".equals(links.require(reply,buyer,ordered.get(0),seller).get("kind")));
            }
            if(action.equals("ACCEPT")){
                var split=PriceAllocation.split(lines,(BigDecimal)session.get("latest"));
                if(!db.now().isBefore(time(session,"expires"))){finish(session,"EXPIRED",null,"超过有效期",null);return null;}
                var legs=reservations.agreed(principal,ordered,deal);
                for(int i=0;i<legs.size();i++)current(db.update("UPDATE negotiation_items SET trade_leg=?, final_price=? WHERE deal_id=? AND product_id=? AND trade_leg IS NULL",
                        legs.get(i),split.get(ordered.get(i)),deal,ordered.get(i))==1);
                if(reply!=null)links.attach(reply,legs.get(0),null);
                finish(session,"ACCEPTED",actor,null,legs.get(0));
            }else{
                int minutes=cmd.minutes==null?1440:cmd.minutes;
                check(Set.of(30,120,360,720,1440,2880).contains(minutes));
                BigDecimal amount=cmd.amount;
                check(PriceAllocation.cents(amount)>0 && amount.compareTo(gross)<0);
                PriceAllocation.split(lines,amount);
                now=db.now();
                var deadline=first?now.plusDays(7):time(session,"deadline");
                var expires=now.plusMinutes(minutes);
                if(expires.isAfter(deadline))expires=deadline;
                if(first){
                    db.update("""
                        INSERT INTO negotiations(id,buyer,seller,products_key,state,turn,original,latest,recipient,expires,deadline,reply_id)
                        VALUES(?,?,?,?,'ACTIVE',1,?,?,?,?,?,?)
                        """,deal,buyer,seller,key,gross,amount,peer,expires,deadline,reply);
                    for(var p:rows)db.update("INSERT INTO negotiation_items(deal_id,product_id,revision,title,price) VALUES(?,?,?,LEFT(?,160),?)",
                            deal,p.get("id"),p.get("trade_version"),p.get("title"),p.get("price"));
                }else{
                    current(turn<10 && now.isBefore(time(session,"expires")));
                    var last=(BigDecimal)session.get("latest");
                    var mine=turn==1?gross:(BigDecimal)db.one("SELECT amount FROM offer_rounds WHERE deal_id=? AND turn=?",deal,turn-1).get("amount");
                    check(actor==buyer?amount.compareTo(last)<0 && amount.compareTo(mine)>0:amount.compareTo(last)>0 && amount.compareTo(mine)<0);
                    current(db.update("UPDATE offer_rounds SET state='COUNTERED' WHERE pending=?",deal)==1);
                    db.update("UPDATE negotiations SET turn=turn+1,revision=revision+1,latest=?,recipient=?,expires=?,changed=? WHERE id=?",amount,peer,expires,now,deal);
                    turn++;
                }
                db.update("INSERT INTO offer_rounds(deal_id,turn,author,amount,note,sent,expires,state) VALUES(?,?,?,?,?,?,?,'PENDING')",deal,turn,actor,amount,note,now,expires);
                db.task("NEGOTIATION","OFFER_EXPIRY",deal,expires,""+turn);
                db.task("NEGOTIATION","OFFER_REMIND",deal,expires.minusMinutes(10),""+turn);
                publish(locked(deal),actor,first?"OPEN":"COUNTER",first?(rows.size()>1?"收到组合报价":"收到正式报价"):"收到新的还价");
            }
        }
        db.update("INSERT INTO offer_commands(actor,request_id,fingerprint,deal_id,revision) VALUES(?,?,?,?,?)",actor,cmd.request.toString(),hash,deal,id(locked(deal),"revision"));
        return deal;
    }

    private Map<String,Object> locked(long deal){
        return db.one("SELECT * FROM negotiations WHERE id=? FOR UPDATE",deal);
    }
    private void publish(Map<String,Object> session,Long actor,String event,String title){
        long deal=id(session,"id"),buyer=id(session,"buyer"),seller=id(session,"seller");
        int turn=(int)id(session,"turn");
        String key="offer:"+deal+":"+session.get("revision");
        db.audit("NEGOTIATION",deal,actor,"OFFER_"+event,"turn="+turn);
        db.cards.project(buyer,seller,key,"OFFER_"+event,deal,turn,items(deal).get(0),
            session.get("trade_id")==null?null:id(session,"trade_id"),null);
        for(long user:new long[]{buyer,seller})
            if(actor==null || user!=actor || event.equals("ACCEPTED"))
                db.notify("NEGOTIATION",deal,user,"OFFER_"+event,title,key);
    }
    private void finish(Map<String,Object> s,String state,Long actor,String note,Long trade){
        long deal=id(s,"id");
        current(db.update("UPDATE offer_rounds SET state=? WHERE pending=?",state,deal)==1);
        current(db.update("""
            UPDATE negotiations SET state=?,revision=revision+1,closed_by=?,reason=?,trade_id=?,changed=UTC_TIMESTAMP(3)
            WHERE id=? AND state='ACTIVE'
            """,state,actor,note,trade,deal)==1);
        publish(locked(deal),actor,state,switch(state){
            case "ACCEPTED"->"已达成议价并创建交易";
            case "WITHDRAWN"->"报价已撤回";
            case "REJECTED"->"报价已拒绝";
            case "EXPIRED"->"报价已到期";
            case "INVALIDATED"->"商品条件变化，报价已失效";
            default->"议价已结束";
        });
    }
    private boolean expireOrInvalidate(Map<String,Object> s){
        if(!db.now().isBefore(time(s,"expires"))){
            finish(s,"EXPIRED",null,"超过有效期",null);return true;
        }
        if(db.count("SELECT COUNT(*) FROM negotiation_items i JOIN products p ON p.id=i.product_id WHERE i.deal_id=? AND i.revision<>p.trade_version",s.get("id"))>0){
            finish(s,"INVALIDATED",null,"商品已编辑、上下架或被其他交易占用",null);return true;
        }
        return false;
    }
    @Override public boolean supports(String type){return "OFFER_EXPIRY".equals(type)||"OFFER_REMIND".equals(type);}
    @Override public void execute(ClaimedTask claim){
        check("NEGOTIATION".equals(claim.businessType()));
        sweep(claim.businessId(),claim.taskType().equals("OFFER_REMIND"));
    }
    private void sweep(long deal,boolean remind){
        ReservationTransactionRetry.execute(()->tx.execute(txStatus->{
            for(long product:items(deal))db.lock(product);
            var row=db.one("SELECT buyer,seller FROM negotiations WHERE id=?",deal);
            db.cards.participants(id(row,"buyer"),id(row,"seller"),false);
            var session=locked(deal);
            if("ACTIVE".equals(session.get("state")) && !expireOrInvalidate(session) && remind
                    && !time(session,"expires").isAfter(db.now().plusMinutes(10))){
                db.notify("NEGOTIATION",deal,id(session,"recipient"),"OFFER_REMIND","当前报价即将到期","remind:"+deal+":"+session.get("turn"));
            }
            return true;
        }));
    }
    @org.springframework.beans.factory.annotation.Value("${neighbortrade.tasks.enabled:true}") boolean enabled;
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=5000)
    public void invalidate(){
        if(!enabled)return;
        for(long deal:db.jdbc.queryForList("""
            SELECT d.id FROM negotiations d WHERE d.state='ACTIVE' AND EXISTS(
                SELECT 1 FROM negotiation_items i JOIN products p ON i.product_id=p.id
                WHERE i.deal_id=d.id AND i.revision<>p.trade_version) LIMIT 40
            """,Long.class))sweep(deal,false);
    }

    static final String HEAD="""
        SELECT d.*,u.display_name AS buyerName,v.display_name AS sellerName,
          r.status AS tradeState,i.title,i.product_id AS productId,
          (SELECT pi.id FROM product_images pi JOIN products p ON p.id=pi.product_id
           JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id
           WHERE pi.product_id=i.product_id AND pi.is_cover=1 AND
           """+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.PUBLIC_VISIBILITY_SQL+"""
           LIMIT 1) AS coverId,
          (d.state='ACTIVE' AND d.expires>UTC_TIMESTAMP(3) AND NOT EXISTS(
            SELECT 1 FROM negotiation_items k JOIN products p ON p.id=k.product_id
            WHERE k.deal_id=d.id AND k.revision<>p.trade_version)) AS actionable
        FROM negotiations d JOIN users u ON u.id=d.buyer JOIN users v ON v.id=d.seller
        LEFT JOIN reservations r ON r.id=d.trade_id
        JOIN negotiation_items i ON i.deal_id=d.id AND i.product_id=(
          SELECT MIN(product_id) FROM negotiation_items WHERE deal_id=d.id)
        """;
    public Map<String,Object> detail(long user,long deal){
        var row=db.one(HEAD+" WHERE d.id=? AND ? IN (d.buyer,d.seller)",deal,user);
        row.put("items",db.rows("SELECT i.*,p.delivery_mode FROM negotiation_items i LEFT JOIN products p ON p.id=i.product_id AND p.trade_version=i.revision WHERE i.deal_id=? ORDER BY i.product_id",deal));
        row.put("rounds",db.rows("SELECT * FROM offer_rounds WHERE deal_id=? ORDER BY turn",deal));
        return row;
    }
    public List<Map<String,Object>> prices(long me,long item){
        return priceHistory(me,item,null,100).content();
    }
    public HistoryPage priceHistory(long me,long item,Long before,int size){
        return HistoryPage.read(db,"SELECT h.revision,h.price,h.published",
            "FROM listing_prices h JOIN products p ON p.id=h.product_id WHERE p.seller_id=? AND h.product_id=?",
            List.of(me,item),"h.published","h.revision",before,size);
    }
    public record Filters(String tab,String state,String q,BigDecimal min,BigDecimal max,LocalDate from,LocalDate to,
                          String sort,Long product,int page){}
    public PageResponse<Map<String,Object>> list(long me,Filters f){
        check(f.page>=0 && f.page<=100000);
        var sql=new StringBuilder(" WHERE ? IN (d.buyer,d.seller)");
        var args=new ArrayList<Object>();args.add(me);
        String tab=Objects.toString(f.tab,"all");
        switch(tab){
            case "mine","received","todo","waiting" -> {
                sql.append(switch(tab){
                    case "mine"->" AND d.buyer=?";
                    case "received"->" AND d.seller=?";
                    case "todo"->" AND d.recipient=? AND d.state='ACTIVE' AND d.expires>UTC_TIMESTAMP(3)";
                    default->" AND d.recipient<>? AND d.state='ACTIVE'";
                });args.add(me);
            }
            case "soon"->sql.append(" AND d.state='ACTIVE' AND d.expires BETWEEN UTC_TIMESTAMP(3) AND UTC_TIMESTAMP(3)+INTERVAL 2 HOUR");
            case "history"->sql.append(" AND d.state<>'ACTIVE'");
            case "accepted"->sql.append(" AND d.state='ACCEPTED'");
            default->check(tab.equals("all"));
        }
        if(f.state!=null && !f.state.isBlank()){sql.append(" AND d.state=?");args.add(f.state);}
        if(f.q!=null && !f.q.isBlank()){sql.append(" AND EXISTS(SELECT 1 FROM negotiation_items k WHERE k.deal_id=d.id AND LOCATE(?,k.title)>0)");args.add(text(f.q,100));}
        if(f.product!=null){sql.append(" AND EXISTS(SELECT 1 FROM negotiation_items k WHERE k.deal_id=d.id AND k.product_id=?)");args.add(f.product);}
        if(f.min!=null){sql.append(" AND d.latest>=?");args.add(f.min);}
        if(f.max!=null){sql.append(" AND d.latest<=?");args.add(f.max);}
        if(f.from!=null){sql.append(" AND d.created>=?");args.add(f.from);}
        if(f.to!=null){sql.append(" AND d.created<?");args.add(f.to.plusDays(1));}
        long total=db.count("SELECT COUNT(*) FROM negotiations d"+sql,args.toArray());
        sql.append(" ORDER BY ").append(switch(Objects.toString(f.sort,"")){
            case "amount"->"d.latest DESC";case "due"->"d.expires";default->"d.changed DESC";
        }).append(",d.id DESC LIMIT 20 OFFSET ?");
        args.add(f.page*20);
        return PageResponse.of(db.rows(HEAD+sql,args.toArray()),f.page,20,total);
    }
    public long pending(long me){
        return db.count("""
             SELECT COUNT(*) FROM negotiations d WHERE d.recipient=? AND d.state='ACTIVE' AND d.expires>UTC_TIMESTAMP(3)
              AND NOT EXISTS(SELECT 1 FROM negotiation_items i JOIN products p ON i.product_id=p.id
              WHERE i.deal_id=d.id AND i.revision<>p.trade_version)
             """,me);
    }
}
