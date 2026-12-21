package com.neighbortrade.module.reservation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.module.reservation.repository.ExchangeRepository;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.user.service.AccountAccessService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.neighbortrade.module.reservation.repository.ExchangeRepository.id;

@Service
public class SwapMatcher implements com.neighbortrade.common.contract.SwapNoticePolicy {
    private final ExchangeRepository db;
    private final ObjectMapper json;
    private final AccountAccessService access;
    private final NotificationOutboxService notices;
    public SwapMatcher(ExchangeRepository db,ObjectMapper json,AccountAccessService access,NotificationOutboxService notices){
        this.db=db;this.json=json;this.access=access;this.notices=notices;
    }
    public record Wish(List<Long> products,List<Long> categories,String keywords,String prefer,String area,
                       int minimum,String mode,int count,boolean combine,boolean whole,boolean enabled,
                       boolean subscribe,Long demand,long revision){}
    public record Card(String fingerprint,long peer,List<Long> give,List<Long> take,String reason,
                       int score,boolean mutual,boolean saved,String mode){}
    private static void require(boolean ok){if(!ok)throw new ApiException(ErrorCode.VALIDATION_ERROR);}
    private static void current(boolean ok){if(!ok)throw new ApiException(ErrorCode.CONFLICT,"商品、需求或换物条件已变化，请刷新");}
    private static final String AVAILABLE=ProductVisibilityPolicy.PUBLIC_VISIBILITY_SQL+"""
        AND p.intent_type='EXCHANGE'
        AND NOT EXISTS (SELECT 1 FROM reservations r WHERE r.product_id=p.id AND r.status IN ('PENDING','ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW'))
        AND (p.space_id IS NULL OR EXISTS(SELECT 1 FROM space_members sm JOIN local_spaces ls ON ls.id=sm.space_id
          WHERE sm.user_id=p.seller_id AND sm.space_id=p.space_id AND ls.active=1 AND sm.state='JOINED'))
        """;
    private static final String COLUMNS="p.id,p.seller_id,p.title,p.condition_code,p.defects,p.trade_version,p.delivery_mode,p.category_id,p.city_code,p.exchange_terms";
    private static final String JOINS=" JOIN users s ON s.id=p.seller_id JOIN categories c ON c.id=p.category_id ";
    private boolean blocked(long a,long b){
        return !db.rows("SELECT 1 FROM chat_blocks WHERE (owner=? AND peer=?) OR (owner=? AND peer=?)",a,b,b,a).isEmpty();
    }
    public List<Map<String,Object>> stock(long user,long seller,long before){
        if(!access.access(user).canTrade() || !access.access(seller).canTrade() || blocked(user,seller))return List.of();
        return db.rows("SELECT "+COLUMNS+" FROM products p "+JOINS+" WHERE p.seller_id=? AND p.id<? AND "+AVAILABLE+
            " AND "+ProductVisibilityPolicy.scope(user)+" ORDER BY p.id DESC LIMIT 21",seller,before);
    }
    private Wish decode(Map<String,Object> row){
        try{return json.readValue(row.get("criteria").toString(),Wish.class);}
        catch(Exception e){throw new IllegalStateException("Invalid stored wish",e);}
    }
    public Optional<Wish> mine(long user){
        return db.rows("SELECT criteria FROM swap_wishes WHERE user_id=?",user).stream().findFirst().map(this::decode);
    }
    @Transactional
    public Wish save(long user,Wish w){
        require(w.products()!=null && w.categories()!=null && w.categories().size()<=10 && w.products().size()<=5 &&
            new HashSet<>(w.products()).size()==w.products().size() && w.products().stream().allMatch(x->x!=null&&x>0)
            && w.categories().stream().allMatch(x->x!=null&&x>0) && w.minimum()>=0 && w.minimum()<=5 &&
            w.mode()!=null && Set.of("ANY","MAIL","MEET").contains(w.mode()) && w.count()>=1 && w.count()<=5 &&
            w.area()!=null && w.area().length()<=120 && w.keywords()!=null && w.keywords().length()<=120 &&
            w.prefer()!=null && w.prefer().length()<=120 && (!w.enabled() || !w.products().isEmpty() &&
            (!w.categories().isEmpty() || !w.keywords().isBlank()) && (w.combine() || w.count()==1 && (!w.whole() || w.products().size()==1))));
        var versions=new TreeMap<Long,Long>();
        if(w.enabled()){
            current(access.access(user).canTrade());
            for(long p:new TreeSet<>(w.products())){
                var row=db.one("SELECT "+COLUMNS+" FROM products p "+JOINS+" WHERE p.id=? AND p.seller_id=? AND "+AVAILABLE+" FOR UPDATE",p,user);
                versions.put(p,id(row,"trade_version"));
            }
        }
        Long demandRevision=null;
        if(w.demand()!=null && w.enabled()){
            var d=db.one("SELECT revision,offered_id,delivery FROM demands WHERE id=? AND owner_id=? AND kind='SWAP' AND state='PUBLISHED' AND expires>UTC_TIMESTAMP(3) FOR UPDATE",w.demand(),user);
            current(d.get("offered_id")==null || versions.containsKey(id(d,"offered_id")));
            current("ANY".equals(d.get("delivery")) || w.mode().equals(d.get("delivery")));
            demandRevision=id(d,"revision");
        }
        db.one("SELECT id FROM users WHERE id=? FOR UPDATE",user);
        var rows=db.rows("SELECT * FROM swap_wishes WHERE user_id=? FOR UPDATE",user);
        long rev=rows.isEmpty()?0:id(rows.get(0),"revision");
        current(w.revision()==rev);
        var next=new Wish(w.products(),w.categories(),w.keywords(),w.prefer(),w.area(),w.minimum(),w.mode(),w.count(),w.combine(),w.whole(),w.enabled(),w.subscribe(),w.demand(),rev+1);
        String value;
        try{value=json.writeValueAsString(next);}catch(Exception e){throw new IllegalStateException(e);}
        db.change("""
            INSERT INTO swap_wishes(user_id,revision,enabled,notify_me,demand_id,demand_version,criteria) VALUES(?,?,?,?,?,?,?)
            ON DUPLICATE KEY UPDATE revision=VALUES(revision),enabled=VALUES(enabled),notify_me=VALUES(notify_me),
            demand_id=VALUES(demand_id),demand_version=VALUES(demand_version),criteria=VALUES(criteria),next_scan=UTC_TIMESTAMP(3)
            """,user,rev+1,w.enabled(),w.subscribe(),w.demand(),demandRevision,value);
        db.change("DELETE FROM swap_choices WHERE user_id=?",user);
        versions.forEach((p,v)->db.change("INSERT INTO swap_choices VALUES(?,?,?)",user,p,v));
        return next;
    }

    // Candidate and item budgets are independent. Keep whole groups intact when applying visibility.
    private record Pool(Wish wish,List<Map<String,Object>> pieces){}
    private Map<Long,Pool> pools(long user,List<Long> page){
        // IDs originate exclusively in the indexed server-side seek below.
        var selected=new ArrayList<>(page); selected.add(user);
        String ids=String.join(",",selected.stream().map(String::valueOf).toList());
        var rows=db.rows("""
            WITH pool AS (
              SELECT user_id,criteria FROM swap_wishes w
              WHERE enabled=1 AND user_id IN (%s) AND
              (demand_id IS NULL OR EXISTS(SELECT 1 FROM demands d WHERE d.id=w.demand_id AND d.revision=w.demand_version
                AND d.state='PUBLISHED' AND d.expires>UTC_TIMESTAMP(3)))
              AND NOT EXISTS(SELECT 1 FROM chat_blocks WHERE (owner=? AND peer=w.user_id) OR (owner=w.user_id AND peer=?))
              AND NOT EXISTS(SELECT 1 FROM punishments b WHERE b.user_id=w.user_id AND b.status='ACTIVE'
                AND b.scope_code IN ('ALL','ACCOUNT','LOGIN','TRADING','COMMUNICATION')
                AND b.start_at<=UTC_TIMESTAMP(3) AND (b.is_permanent=1 OR b.end_at>UTC_TIMESTAMP(3)))

            )
            SELECT w.criteria,
            """.formatted(ids)+COLUMNS+" FROM pool w JOIN swap_choices i ON i.user_id=w.user_id JOIN products p ON p.id=i.product_id AND p.seller_id=i.user_id AND p.trade_version=i.revision "+
            JOINS+" WHERE "+AVAILABLE+" AND "+ProductVisibilityPolicy.scope(user)+" ORDER BY w.user_id,p.id",user,user);
        var result=new TreeMap<Long,Pool>();
        for(var r:rows)result.computeIfAbsent(id(r,"seller_id"),k->new Pool(decode(r),new ArrayList<>())).pieces.add(r);
        return result;
    }
    private static boolean any(String terms,String value){
        return terms.isBlank() || Arrays.stream(terms.toLowerCase(Locale.ROOT).split("[,，、 ]+")).filter(x->!x.isBlank()).anyMatch(value.toLowerCase(Locale.ROOT)::contains);
    }
    private static int score(Wish want,Map<String,Object> p){
        int quality=List.of("POOR","FAIR","GOOD","LIKE_NEW","NEW").indexOf(p.get("condition_code"))+1;
        String title=p.get("title").toString();
        if(quality<want.minimum() || !want.categories().isEmpty() && !want.categories().contains(id(p,"category_id")) ||
           !any(want.keywords(),title) || !want.area().isBlank() && !Arrays.asList(want.area().split("[,，、 ]+")).contains(Objects.toString(p.get("city_code"),"")))return 0;
        return 60+quality*5+(!want.prefer().isBlank()&&any(want.prefer(),title)?15:0);
    }
    private record Choice(List<Long> ids,int score,String titles,String mode){}
    private static List<Choice> choices(Pool from,Wish want){
        var out=new ArrayList<Choice>();
        var w=from.wish;
        if(w.whole() && from.pieces.size()!=w.products().size())return out;
        for(int mask=1;mask<(1<<from.pieces.size());mask++){
            int count=Integer.bitCount(mask);
            if(w.whole() && count!=w.products().size() || !w.combine() && count>1)continue;
            var modes=new HashSet<>(List.of(w.mode(),want.mode()));
            int rank=100;var ids=new ArrayList<Long>();var titles=new StringJoiner("、");
            for(int i=0;i<from.pieces.size();i++)if((mask&(1<<i))!=0){
                var p=from.pieces.get(i);ids.add(id(p,"id"));titles.add(p.get("title").toString());
                rank=Math.min(rank,score(want,p));modes.add(Objects.toString(p.get("delivery_mode"),"ANY"));
            }
            modes.remove("ANY");
            if(modes.size()<2)out.add(new Choice(ids,count==want.count()?rank:0,titles.toString(),modes.stream().findFirst().orElse("ANY")));
        }
        return out;
    }
    private static String key(long user,long peer,Pool a,Pool b,Choice give,Choice take){
        try{
            String raw=List.of(user,peer,a.wish.revision(),b.wish.revision(),give.ids,take.ids).toString();
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        }catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public Map<String,Object> totals(long user){
        return db.one("""
           SELECT COUNT(*) AS trades,COALESCE(SUM((SELECT COUNT(*) FROM exchange_snapshots s WHERE s.proposal_id=e.id)),0) AS pieces
           FROM exchange_proposals e WHERE e.status='COMPLETED' AND (proposer_id=? OR counterparty_id=?)
           """,user,user);
    }
    public record Results(List<Card> cards,long next,int scanned){}
    public Results matches(long user,long after){
        require(after>=0);
        var page=db.rows("SELECT user_id FROM swap_wishes WHERE enabled=1 AND user_id>? AND user_id<>? ORDER BY user_id LIMIT 101",after,user)
            .stream().map(row->id(row,"user_id")).toList();
        var pool=pools(user,page.stream().limit(100).toList());
        var own=pool.remove(user);
        if(own==null)return new Results(List.of(),0,0);
        var decisions=new HashMap<String,String>();
        db.rows("SELECT fingerprint,decision FROM swap_feedback WHERE user_id=? AND decision<>'OPEN'",user)
            .forEach(r->decisions.put(r.get("fingerprint").toString(),r.get("decision").toString()));
        var allowed=new HashMap<Long,Set<Long>>();
        for(var row:db.rows("""
            SELECT w.user_id,p.id FROM swap_wishes w JOIN swap_choices i ON i.user_id=?
            JOIN products p ON p.id=i.product_id WHERE w.user_id IN (
            """+String.join(",",pool.keySet().stream().map(String::valueOf).toList())+
            (pool.isEmpty()?"NULL": "")+") AND "+ProductVisibilityPolicy.scope(0).replace("sm.user_id=0","sm.user_id=w.user_id"),user))
            allowed.computeIfAbsent(id(row,"user_id"),k->new HashSet<>()).add(id(row,"id"));
        List<Card> result=new ArrayList<>();

        for(var entry:pool.entrySet()){

            long peer=entry.getKey();
            Pool other=entry.getValue();
            var give=choices(own,other.wish);
            var take=choices(other,own.wish);
            Card best=null;
            for(Choice g:give){
                if(g.score==0 || !allowed.getOrDefault(peer,Set.of()).containsAll(g.ids))continue;
                for(Choice h:take){
                    if(!"ANY".equals(g.mode) && !"ANY".equals(h.mode) && !g.mode.equals(h.mode))continue;
                    int score=h.score==0?g.score/2:Math.min(g.score,h.score);
                    if(best!=null && best.score>=score)continue;
                    String fingerprint=key(user,peer,own,other,g,h);
                    String decision=decisions.get(fingerprint);
                    if("IGNORE".equals(decision))continue;
                    String mode="ANY".equals(g.mode)?h.mode:g.mode;
                    String reason="你的「"+g.titles+"」符合对方需求。对方「"+h.titles+"」"+
                        (h.score>0?"符合你的件数、成色及筛选条件。":"未满足你的全部条件，可联系对方调整。")+
                        switch(mode){case "MEET"->"双方支持面交。";case "MAIL"->"双方支持邮寄。";default->"交付方式可协商。";};
                    best=new Card(fingerprint,peer,g.ids,h.ids,reason,score,h.score>0,"SAVE".equals(decision),mode);
                }
            }
            if(best!=null)result.add(best);
        }
        result.sort(Comparator.comparingInt(Card::score).reversed().thenComparingLong(Card::peer));
        return new Results(result,page.size()>100?page.get(99):0,Math.min(page.size(),100));
    }
    @Transactional
    public void decide(long user,String key,String action,long after){
        require(Set.of("SAVE","IGNORE","OPEN").contains(action));
        current(matches(user,after).cards.stream().anyMatch(c->c.fingerprint.equals(key)));
        db.change("INSERT INTO swap_feedback(user_id,fingerprint,decision) VALUES(?,?,?) ON DUPLICATE KEY UPDATE decision=VALUES(decision)",user,key,action);
    }
    @Override public boolean valid(long user,String dedupe){
        return mine(user).filter(w->w.enabled()&&w.subscribe()).isPresent() &&
            matches(user,0).cards.stream().anyMatch(c->c.mutual && dedupe.equals("match:"+c.fingerprint));
    }
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=60000)
    @Transactional
    public void remind(){
        if(!enabled)return;
        for(var row:db.rows("SELECT user_id FROM swap_wishes WHERE enabled=1 AND notify_me=1 AND next_scan<=UTC_TIMESTAMP(3) ORDER BY next_scan,user_id LIMIT 10 FOR UPDATE SKIP LOCKED")){
            long user=id(row,"user_id");
            db.change("UPDATE swap_wishes SET next_scan=DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 24 HOUR) WHERE user_id=?",user);
            for(Card c:matches(user,0).cards){
                if(!c.mutual)continue;
                db.change("INSERT IGNORE INTO swap_feedback(user_id,fingerprint) VALUES(?,?)",user,c.fingerprint);
                if(db.change("UPDATE swap_feedback SET reminded=1 WHERE user_id=? AND fingerprint=? AND reminded=0 AND decision<>'IGNORE'",user,c.fingerprint)==1){
                    notices.publishBusiness("EXCHANGE",user,user,"SWAP_MATCH","换物推荐","有新的双向匹配，请在换物中心查看最新条件。","match:"+c.fingerprint);
                    break;
                }
            }
        }
    }
    @org.springframework.beans.factory.annotation.Value("${neighbortrade.tasks.enabled:true}") private boolean enabled;
}
