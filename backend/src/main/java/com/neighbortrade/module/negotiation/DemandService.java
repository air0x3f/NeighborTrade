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

import com.neighbortrade.module.product.service.ImageValidationService;
import com.neighbortrade.module.reservation.service.*;
import com.neighbortrade.module.notification.service.BusinessTaskHandler;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import static com.neighbortrade.module.negotiation.TradingStore.*;

@Service
public class DemandService implements BusinessTaskHandler {
    private final TradingStore db;
    private final ImageValidationService validation;
    private final ReservationService reservations;
    private final ExchangeService exchange;
    private final DemandLinks links;
    public DemandService(TradingStore db,ImageValidationService validation,ReservationService reservations,ExchangeService exchange,DemandLinks links){
        this.db=db;this.validation=validation;this.reservations=reservations;this.exchange=exchange;this.links=links;
    }
    public record Draft(Long id,int revision,String kind,String title,long category,String details,String brand,
                        String model,String quality,String province,String city,String area,String delivery,
                        BigDecimal min,BigDecimal max,int quantity,Long offered,int days,String photo,boolean removePhoto){}
    public record Action(String action,int revision,String note,Long product,Long reply){}
    static boolean staff(AuthenticatedUser user){
        return user.roles().contains("AUDITOR") || user.roles().contains("ADMIN");
    }
    static void safe(String value){
        if(value!=null && value.replaceAll("[\\s.\\-]","").matches("(?is).*(\\d{7}|@|微信|电话|联系方式|qq|https?:|\\d+[号室栋单元]).*"))
            throw new ApiException(ErrorCode.VALIDATION_ERROR,"请勿填写联系方式或详细地址");
    }
    private static final String VISIBLE="""
       d.state='PUBLISHED' AND d.expires>UTC_TIMESTAMP(3) AND u.status='ACTIVE' AND c.is_active=1
       AND (d.kind='BUY' OR (p.trade_version=d.offered_version AND p.listing_status='LISTED'
       AND p.audit_status='APPROVED' AND p.intent_type='EXCHANGE' AND NOT p.members_only AND NOT EXISTS(
         SELECT 1 FROM reservations a WHERE a.active_product_id=p.id)))
       """;
    private static final String FIELDS="""
       SELECT d.id,d.kind,d.owner_id,d.state,d.revision,d.title,d.details,d.category_id,d.brand,d.model_name,d.quality,
         d.province,d.city,d.area_name,d.delivery,d.budget_min,d.budget_max,d.quantity,d.offered_id,
         d.expires,d.published,d.created,d.photo IS NOT NULL AS hasPhoto,c.name AS categoryName,
         u.display_name AS ownerName,p.title AS offeredTitle,
         (SELECT id FROM product_images WHERE product_id=p.id AND is_cover=1 LIMIT 1) AS coverId,
         (SELECT COUNT(*) FROM demand_replies x WHERE x.demand_id=d.id AND x.state='LINKED'
          AND EXISTS(SELECT 1 FROM reservations rr LEFT JOIN exchange_proposals e ON e.first_reservation_id=rr.id
          WHERE (rr.id=x.trade_id OR e.id=x.proposal_id) AND rr.status='COMPLETED')) AS completed,
       """+"("+VISIBLE+") AS visible ";
    private static final String FROM="""
       FROM demands d JOIN users u ON u.id=d.owner_id JOIN categories c ON c.id=d.category_id
       LEFT JOIN products p ON p.id=d.offered_id AND NOT p.members_only
       """;
    private void history(long id,Long actor,String action,String reason){
        db.update("INSERT INTO demand_history(id,demand_id,actor,action,note) VALUES(?,?,?,?,?)",db.next(),id,actor,action,reason);
        db.audit("DEMAND",id,actor,"DEMAND_"+action,"action="+action);
    }
    private void exchangeItem(Map<String,Object> p,long owner){
        allow(id(p,"seller_id")==owner);
        current(flag(p,"available") && "EXCHANGE".equals(p.get("intent_type")));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public long save(AuthenticatedUser user,Draft input){
        db.accounts.requireCapability(user,"LISTING");
        check(input.kind!=null && Set.of("BUY","SWAP").contains(input.kind) && input.title!=null && !input.title.isBlank()
             && input.details!=null && !input.details.isBlank() && input.quantity>=1 && input.quantity<=99
             && input.days>=1 && input.days<=90 && input.delivery!=null && Set.of("ANY","MAIL","MEET").contains(input.delivery));
        check(db.count("SELECT COUNT(*) FROM categories WHERE id=? AND is_active=1",input.category)==1);
        for(String field:new String[]{input.title,input.details,input.brand,input.model,input.province,input.city,input.area,input.quality})safe(field);
        Long version=null;
        if("BUY".equals(input.kind)){
            check(input.offered==null && PriceAllocation.cents(input.max)>0 && input.max.precision()-input.max.scale()<=8);
            if(input.min!=null)check(PriceAllocation.cents(input.min)>=0 && input.min.compareTo(input.max)<=0);
        }else{
            check(input.offered!=null && input.quantity==1 && input.min==null && input.max==null);
            var p=db.lock(input.offered);exchangeItem(p,user.id());current(!flag(p,"members_only"));Delivery.any().and(input.delivery).and(p.get("delivery_mode"));version=id(p,"trade_version");
        }
        var until=db.now().plusDays(input.days);
        long key=input.id==null?db.next():input.id;
        if(input.id!=null){
            var old=db.one("SELECT owner_id,state,revision FROM demands WHERE id=? FOR UPDATE",key);
            allow(id(old,"owner_id")==user.id());
            current(id(old,"revision")==input.revision && Set.of("DRAFT","REJECTED","PAUSED","EXPIRED").contains(old.get("state")) && links.used(key)==0);
        }else{
            db.update("""
               INSERT INTO demands(id,owner_id,kind,state,title,category_id,details,delivery,quantity,budget_max,offered_id,offered_version,expires)
               VALUES(?,?,?,'DRAFT',?,?,?,?,?,?,?,?,?)
               """,key,user.id(),input.kind,input.title.strip().substring(0,Math.min(100,input.title.strip().length())),
               input.category,text(input.details,1200),input.delivery,input.quantity,input.max,input.offered,version,until);
        }
        db.update("""
            UPDATE demands SET kind=?,state='DRAFT',title=?,category_id=?,details=?,brand=?,model_name=?,quality=?,
            province=?,city=?,area_name=?,delivery=?,budget_min=?,budget_max=?,quantity=?,offered_id=?,offered_version=?,
            expires=?,revision=revision+?,reason=NULL,published=NULL WHERE id=?
            """,input.kind,text(input.title,100),input.category,input.details,text(input.brand,50),text(input.model,80),
            text(input.quality,30),text(input.province,30),text(input.city,30),text(input.area,40),input.delivery,
            input.min,input.max,input.quantity,input.offered,version,until,input.id==null?0:1,key);
        if(input.removePhoto)db.update("UPDATE demands SET photo=NULL,mime=NULL WHERE id=?",key);
        if(input.photo!=null){
            check(input.photo.length()<=2_800_000);
            byte[] photo;
            try{photo=Base64.getDecoder().decode(input.photo);}catch(IllegalArgumentException e){throw new ApiException(ErrorCode.VALIDATION_ERROR);}
            var pic=validation.validate(photo);
            check(pic.size()<=8_388_608);
            db.update("UPDATE demands SET photo=?,mime=? WHERE id=?",pic.bytes(),pic.mimeType(),key);
        }
        history(key,user.id(),"DRAFT",null);
        return key;
    }
    private Map<String,Object> locked(long demand){
        return db.one("SELECT id,owner_id,delivery,offered_id,offered_version,state,kind,revision,quantity,expires FROM demands WHERE id=? FOR UPDATE",demand);
    }
    private void transition(Map<String,Object> d,Long actor,String next,String note){
        long demand=id(d,"id"),owner=id(d,"owner_id");
        db.update("UPDATE demands SET state=?,revision=revision+1,reason=?,published=IF(?='PUBLISHED',UTC_TIMESTAMP(3),published) WHERE id=?",next,note,next,demand);
        history(demand,actor,next,note);
        long revision=id(d,"revision")+1;
        if(next.equals("PUBLISHED")){
            var end=time(d,"expires");
            db.task("DEMAND","DEMAND_DUE",demand,end,""+revision);
            if(end.isAfter(db.now().plusHours(6)))db.task("DEMAND","DEMAND_REMIND",demand,end.minusHours(6),""+revision);
        }
        if(Set.of("PUBLISHED","REJECTED","FULFILLED","EXPIRED","PAUSED").contains(next))
            db.notify("DEMAND",demand,owner,"DEMAND_"+next,switch(next){
                case "PUBLISHED"->"需求审核通过";case "REJECTED"->"需求已退回";case "FULFILLED"->"需求已满足";
                case "EXPIRED"->"需求已到期";default->"需求已暂停";
            },"demand:"+demand+":"+revision);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void act(AuthenticatedUser user,long demand,Action a){
        long me=user.id();
        String action=a.action;check(action!=null);
        if(!Set.of("APPROVE","REFUSE","HIDE","DISMISS").contains(action))allow(user.roles().contains("USER"));
        var head=db.one("SELECT owner_id,offered_id FROM demands WHERE id=?",demand);
        long owner=id(head,"owner_id");
        var products=new TreeMap<Long,Map<String,Object>>();
        if(Set.of("RESPOND","SUBMIT","APPROVE").contains(action)){
            var ids=new TreeSet<Long>();
            if(head.get("offered_id")!=null)ids.add(id(head,"offered_id"));
            if(action.equals("RESPOND")){check(a.product!=null);ids.add(a.product);}
            for(long item:ids)products.put(item,db.lock(item));
        }
        if(action.equals("RESPOND"))db.cards.participants(me,owner,true);
        var d=locked(demand);
        current(id(d,"revision")==a.revision);
        String state=d.get("state").toString();
        boolean live=state.equals("PUBLISHED") && db.now().isBefore(time(d,"expires"));
        String reason=text(a.note,300);
        if(d.get("offered_id")!=null && !products.isEmpty()){
            var p=products.get(id(d,"offered_id"));current(p!=null && id(p,"trade_version")==id(d,"offered_version"));exchangeItem(p,owner);
        }
        switch(action){
            case "RESPOND" -> {
                safe(a.note);allow(me!=owner);db.qualified(me);db.qualified(owner);
                current(live && links.used(demand)<id(d,"quantity"));
                var p=products.get(a.product);
                allow(id(p,"seller_id")==me);
                allow(db.count("SELECT COUNT(*) FROM products p WHERE p.id=? AND "+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(owner),a.product)==1);
                current(flag(p,"available") && ("SWAP".equals(d.get("kind"))?"EXCHANGE":"SALE").equals(p.get("intent_type")));
                var modes=Delivery.any().and(d.get("delivery"));
                for(var item:products.values()) modes=modes.and(item.get("delivery_mode"));
                var prev=db.rows("SELECT id,note FROM demand_replies WHERE demand_id=? AND revision=? AND product_id=?",demand,a.revision,a.product);
                if(!prev.isEmpty()){current(Objects.equals(prev.get(0).get("note"),reason));return;}
                long reply=db.next();
                db.update("INSERT INTO demand_replies(id,demand_id,revision,responder,product_id,product_version,note,state) VALUES(?,?,?,?,?,?,?,'SENT')",
                    reply,demand,a.revision,me,a.product,p.get("trade_version"),reason);
                db.cards.project(me,owner,"response:"+reply,"DEMAND_RESPONSE",null,null,a.product,null,demand);
                db.notify("DEMAND",demand,owner,"DEMAND_RESPONSE","收到新的需求响应","response:"+reply);
            }
            case "DECLINE","WITHDRAW" -> {
                var r=db.one("SELECT responder,state FROM demand_replies WHERE id=? AND demand_id=? FOR UPDATE",a.reply,demand);
                allow(action.equals("DECLINE")?owner==me:id(r,"responder")==me);
                current("SENT".equals(r.get("state")));
                db.update("UPDATE demand_replies SET state=? WHERE id=?",action.equals("DECLINE")?"REJECTED":"WITHDRAWN",a.reply);
                history(demand,me,action,reason);
            }
            case "REPORT" -> {
                allow(me!=owner);current(live);check(reason!=null && !reason.isBlank());
                if(db.count("SELECT COUNT(*) FROM demand_history WHERE demand_id=? AND actor=? AND action='REPORT'",demand,me)==0)
                    history(demand,me,action,reason);
            }
            case "APPROVE","REFUSE","HIDE","DISMISS" -> {
                allow(staff(user) && owner!=me);
                if(action.equals("HIDE") || action.equals("DISMISS")){
                    current(live);
                    if(action.equals("DISMISS")){history(demand,me,"DISMISS",reason);return;}
                }else current(state.equals("PENDING_REVIEW"));
                if(action.equals("APPROVE")){
                    db.qualified(owner);current(time(d,"expires").isAfter(db.now()));transition(d,me,"PUBLISHED",null);
                }else{
                    check(reason!=null && !reason.isBlank());
                    transition(d,me,action.equals("HIDE")?"PAUSED":"REJECTED",reason);
                }
            }
            default -> {
                allow(me==owner);
                switch(action){
                    case "SUBMIT" -> {
                        db.accounts.requireCapability(user,"LISTING");
                        current(Set.of("DRAFT","PAUSED","REJECTED").contains(state) && db.now().isBefore(time(d,"expires")));
                        transition(d,me,"PENDING_REVIEW",null);
                    }
                    case "PAUSE" -> {current(live);transition(d,me,"PAUSED",null);}
                    case "CLOSE" -> {current(!Set.of("CLOSED","FULFILLED").contains(state));transition(d,me,"CLOSED",null);}
                    case "FULFILL" -> {current(live && links.used(demand)==completed(demand));transition(d,me,"FULFILLED","发布者自行标记");}
                    default -> throw new ApiException(ErrorCode.VALIDATION_ERROR);
                }
            }
        }
    }

    public record Query(String tab,String kind,String q,Long category,String province,String city,String quality,
                        String delivery,BigDecimal min,BigDecimal max,String sort,int page){}
    private static final String REPORTS="""
        EXISTS(SELECT 1 FROM demand_history h WHERE h.demand_id=d.id AND h.action='REPORT'
          AND h.id>COALESCE((SELECT MAX(j.id) FROM demand_history j WHERE j.demand_id=d.id AND j.action IN ('DISMISS','PAUSED')),0))
        """;
    public PageResponse<Map<String,Object>> list(AuthenticatedUser user,Query q){
        check(q.page>=0 && q.page<100000);
        var sql=new StringBuilder(FROM+" WHERE ");
        var args=new ArrayList<Object>();
        switch(Objects.toString(q.tab,"hall")){
            case "mine"->{allow(user!=null);sql.append("d.owner_id=?");args.add(user.id());}
            case "replies"->{allow(user!=null);sql.append("EXISTS(SELECT 1 FROM demand_replies x WHERE x.demand_id=d.id AND x.responder=?)");args.add(user.id());}
            case "audit"->{allow(user!=null && staff(user));sql.append("(d.state='PENDING_REVIEW' OR d.state='PUBLISHED' AND "+REPORTS+")");}
            default->sql.append(VISIBLE);
        }
        if(q.q!=null&&!q.q.isBlank()){sql.append(" AND LOCATE(?,CONCAT(d.title,d.details,COALESCE(d.brand,''),COALESCE(d.model_name,'')))>0");args.add(text(q.q,80));}
        String[] keys={"kind","province","city","quality","delivery","category_id"};
        Object[] values={q.kind,q.province,q.city,q.quality,q.delivery,q.category};
        for(int i=0;i<keys.length;i++)if(values[i]!=null && !values[i].toString().isBlank()){
            sql.append(" AND d.").append(keys[i]).append("=?");args.add(values[i]);
        }
        if(q.min!=null){sql.append(" AND d.budget_max>=?");args.add(q.min);}
        if(q.max!=null){sql.append(" AND COALESCE(d.budget_min,0)<=?");args.add(q.max);}
        long total=db.count("SELECT COUNT(*) "+sql,args.toArray());
        sql.append("due".equals(q.sort)?" ORDER BY d.expires":" ORDER BY COALESCE(d.published,d.created) DESC");
        args.add(q.page*20);
        return PageResponse.of(db.rows(FIELDS+sql+",d.id DESC LIMIT 20 OFFSET ?",args.toArray()),q.page,20,total);
    }

    private int completed(long demand){
        return (int)db.count("SELECT COUNT(*) "+DemandLinks.EFFECTIVE+" AND r.status='COMPLETED'",demand);
    }
    private Map<String,Object> view(AuthenticatedUser user,long demand){
        var d=db.one(FIELDS+FROM+" WHERE d.id=?",demand);
        allow(flag(d,"visible") || user!=null && (user.id()==id(d,"owner_id") || staff(user)
                || db.count("SELECT COUNT(*) FROM demand_replies WHERE demand_id=? AND responder=? AND revision=?",demand,user.id(),d.get("revision"))>0));
        return d;
    }
    public Map<String,Object> detail(AuthenticatedUser user,long demand){
        var d=view(user,demand);
        int used=links.used(demand);
        d.put("processing",Math.max(0,used-completed(demand)));
        d.put("remaining",Math.max(0,id(d,"quantity")-used));
        if(user!=null){
            boolean owner=user.id()==id(d,"owner_id");
            if(owner || staff(user))d.put("reason",db.one("SELECT reason FROM demands WHERE id=?",demand).get("reason"));
            if(staff(user) && !owner)d.put("reports",db.rows("SELECT note,happened FROM demand_history WHERE demand_id=? AND action='REPORT' ORDER BY id DESC LIMIT 30",demand));
            var page=history(user,demand,owner,null,100);
            d.put("replies",page.content());
            d.put("replyCursor",page.nextCursor());
            d.put("replyTotal",page.total());
        }
        return d;
    }
    public HistoryPage replies(AuthenticatedUser user,long demand,Long before,int size){
        allow(user!=null);
        var d=view(user,demand);
        return history(user,demand,user.id()==id(d,"owner_id"),before,size);
    }
    private HistoryPage history(AuthenticatedUser user,long demand,boolean owner,Long before,int size){
        String select="""
                 SELECT x.*,p.delivery_mode,p.title,p.price,p.negotiable,p.trade_version,p.bundle_offer,e.status AS exchangeStatus,
                 COALESCE(x.trade_id,e.first_reservation_id) AS linkedTrade,r.status AS tradeStatus,
                 (x.revision=d.revision AND x.product_version=p.trade_version AND p.listing_status='LISTED' AND p.audit_status='APPROVED') AS validItem
                 """;
        String scope="""
                 FROM demand_replies x JOIN products p ON p.id=x.product_id JOIN demands d ON x.demand_id=d.id
                 LEFT JOIN exchange_proposals e ON e.id=x.proposal_id LEFT JOIN reservations r ON r.id=COALESCE(x.trade_id,e.first_reservation_id)
                 WHERE x.demand_id=?
                 """;
        scope+=" AND "+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(user.id());
        if(!owner) scope+=" AND x.responder=?";
        return HistoryPage.read(db,select,scope,owner?List.of(demand):List.of(demand,user.id()),"x.created","x.id",before,size);
    }
    public Map<String,Object> photo(AuthenticatedUser user,long demand){
        view(user,demand);return db.one("SELECT photo,mime FROM demands WHERE id=? AND photo IS NOT NULL",demand);
    }
    public List<Map<String,Object>> options(long me,Long demand){
        if(demand==null)return db.rows("SELECT p.id,p.title,p.delivery_mode,p.price FROM products p JOIN users u ON p.seller_id=u.id JOIN categories c ON p.category_id=c.id WHERE p.seller_id=? AND p.intent_type='EXCHANGE' AND NOT p.members_only AND "
                +TradingStore.AVAILABLE+" ORDER BY p.id DESC LIMIT 100",me);
        var d=view(null,demand);allow(id(d,"owner_id")!=me);
        return db.rows("""
            SELECT p.id,p.title,p.delivery_mode,p.price, (p.delivery_mode IS NULL OR (d.offered_id IS NOT NULL AND o.delivery_mode IS NULL)) AS unknownMode,
              p.category_id=d.category_id AS sameCategory,
              (LOCATE(p.title,d.title)>0 OR LOCATE(d.title,p.title)>0 OR (LENGTH(d.brand)>0 AND LOCATE(d.brand,p.title)>0)) AS keywordMatch,
              p.condition_code=d.quality AS sameQuality, p.city_code=d.city AS sameCity,
              p.price BETWEEN COALESCE(d.budget_min,0) AND d.budget_max AS budgetMatch
            FROM products p JOIN users u ON p.seller_id=u.id JOIN categories c ON p.category_id=c.id JOIN demands d ON d.id=?
            LEFT JOIN products o ON o.id=d.offered_id
            WHERE (p.delivery_mode IS NULL OR p.delivery_mode='ANY' OR d.delivery IN ('ANY',p.delivery_mode))
            AND (o.delivery_mode IS NULL OR o.delivery_mode='ANY' OR p.delivery_mode IS NULL OR p.delivery_mode IN ('ANY',o.delivery_mode))
            AND p.seller_id=? AND p.intent_type=IF(d.kind='BUY','SALE','EXCHANGE') AND
            """+TradingStore.AVAILABLE+" AND "+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(id(d,"owner_id"))+"""
            ORDER BY sameCategory DESC,keywordMatch DESC,budgetMatch DESC,sameQuality DESC,sameCity DESC,p.id DESC LIMIT 100
            """,demand,me);
    }
    public Map<String,Object> convert(AuthenticatedUser user,long reply){
        var head=db.one("""
            SELECT x.*,d.owner_id,d.offered_id FROM demand_replies x JOIN demands d ON d.id=x.demand_id
            WHERE x.id=? AND d.owner_id=?
            """,reply,user.id());
        boolean swap=head.get("offered_id")!=null;
        String result=swap?"proposal_id":"trade_id";
        if(head.get(result)!=null)return Map.of(result,head.get(result));
        long target=id(head,"product_id"),seller=id(head,"responder");
        Runnable validate=()->{
            db.cards.participants(user.id(),seller,true);
            db.qualified(user.id());db.qualified(seller);
            var d=links.require(reply,user.id(),target,seller);
            current(Objects.equals(d.get("offered_id"),head.get("offered_id")));
        };
        long linked=swap?exchange.fromDemand(user,id(head,"offered_id"),target,"求换需求 #"+head.get("demand_id"),
                UUID.randomUUID().toString(),validate,key->links.attach(reply,null,key)):
                reservations.fromDemand(user,target,validate,key->links.attach(reply,key,null));
        return Map.of(result,linked);
    }
    public boolean supports(String type){return "DEMAND_DUE".equals(type)||"DEMAND_REMIND".equals(type);}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void execute(ClaimedTask claim){
        long demand=claim.businessId();
        var d=locked(demand);
        if(!"PUBLISHED".equals(d.get("state")))return;
        var now=db.now();
        if(!time(d,"expires").isAfter(now))transition(d,null,"EXPIRED",null);
        else if(!time(d,"expires").isAfter(now.plusHours(6)))
            db.notify("DEMAND",demand,id(d,"owner_id"),"DEMAND_REMIND","需求即将到期","due:"+demand+":"+d.get("revision"));
    }
    @org.springframework.beans.factory.annotation.Value("${neighbortrade.tasks.enabled:true}") boolean enabled;
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=8000)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void sync(){
        if(!enabled)return;
        for(long demand:db.jdbc.queryForList("""
            SELECT d.id FROM demands d WHERE d.state IN ('PUBLISHED','PAUSED','EXPIRED') AND d.quantity<=(
              SELECT COUNT(*) FROM demand_replies x LEFT JOIN exchange_proposals e ON e.id=x.proposal_id
              JOIN reservations r ON r.id=COALESCE(x.trade_id,e.first_reservation_id)
              WHERE x.demand_id=d.id AND r.status='COMPLETED') ORDER BY d.id LIMIT 20
            """,Long.class)){
            var d=locked(demand);
            if(Set.of("PUBLISHED","PAUSED","EXPIRED").contains(d.get("state")) && completed(demand)>=id(d,"quantity"))
                transition(d,null,"FULFILLED",null);
        }
    }
}
