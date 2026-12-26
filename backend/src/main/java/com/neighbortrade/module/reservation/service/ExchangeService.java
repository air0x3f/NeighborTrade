package com.neighbortrade.module.reservation.service;
import com.neighbortrade.common.contract.Delivery;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.reservation.repository.*;
import com.neighbortrade.module.product.repository.*;
import com.neighbortrade.module.product.service.ProductImageStorage;
import com.neighbortrade.module.product.entity.*;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.time.*;
import java.security.MessageDigest;
import static com.neighbortrade.module.reservation.repository.ExchangeRepository.*;

/** A proposal is non-occupying; acceptance creates constrained reservation legs atomically. */
@Service
public class ExchangeService {
    private final ExchangeRepository db; private final ProductWriteRepository products;
    private final ProductReadRepository readProducts; private final ProductImageWriteRepository images;
    private final ReservationWriteRepository reservations; private final ReservationSnapshotImageService copier;
    private final ReservationSnapshotCleanupService cleanup; private final ProductImageStorage storage;
    private final SnowflakeIdGenerator ids; private final AccountAccessService accounts;
    private final WaitlistService waitlist;
    private final NotificationOutboxService outbox; private final TransactionTemplate tx;
    public ExchangeService(ExchangeRepository db,ProductWriteRepository products,ProductReadRepository readProducts,
        ProductImageWriteRepository images,ReservationWriteRepository reservations,ReservationSnapshotImageService copier,
        ReservationSnapshotCleanupService cleanup,ProductImageStorage storage,SnowflakeIdGenerator ids,
        AccountAccessService accounts,NotificationOutboxService outbox,PlatformTransactionManager manager,WaitlistService waitlist) {
        this.db=db;this.products=products;this.readProducts=readProducts;this.images=images;this.reservations=reservations;
        this.copier=copier;this.cleanup=cleanup;this.storage=storage;this.ids=ids;this.accounts=accounts;this.outbox=outbox;
        this.waitlist=waitlist;
        tx=new TransactionTemplate(manager);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public long create(AuthenticatedUser actor,long offered,long target,String message,String key) {
        return fromDemand(actor,offered,target,message,key,()->{},id->{});
    }
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public long fromDemand(AuthenticatedUser actor,long offered,long target,String message,String key,Runnable validate,java.util.function.LongConsumer bind) {
        String normalized=text(message,2000);if(offered==target || key==null || !key.matches("[0-9a-fA-F-]{36}"))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        return ReservationTransactionRetry.execute(()-> {
            List<String> copied=new ArrayList<>();
            try { return tx.execute(status -> {
                lockProducts(offered,target);
                var existing=db.rows("SELECT * FROM exchange_proposals WHERE proposer_id=? AND idempotency_key=?",actor.id(),key);
                if(!existing.isEmpty()) { var old=existing.get(0);if(old.get("chain_id")!=null || id(old,"offered_product_id")!=offered || id(old,"target_product_id")!=target || !normalized.equals(old.get("offer_message")))throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);return id(old,"id"); }
                validate.run();
                var left=eligible(offered);var right=eligible(target);
                db.one("SELECT p.id FROM products p WHERE p.id=? AND "+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(right.sellerId()),offered);
                if(!left.sellerId().equals(actor.id()) || right.sellerId().equals(actor.id()))throw new ApiException(ErrorCode.FORBIDDEN);
                accounts.requireCapability(new AuthenticatedUser(right.sellerId(),"","",Set.of("USER")),"TRADING");
                long proposal=ids.nextId();db.change("INSERT INTO exchange_proposals(id,proposer_id,counterparty_id,offered_product_id,target_product_id,offer_message,expires_at,expected_offered_updated_at,expected_target_updated_at,idempotency_key) VALUES (?,?,?,?,?,?,?,?,?,?)",proposal,actor.id(),right.sellerId(),offered,target,normalized,db.now().plusHours(24),left.updatedAt(),right.updatedAt(),key);
                snapshot(proposal,offered,"OFFERED",copied);snapshot(proposal,target,"TARGET",copied);
                db.change("UPDATE exchange_proposals SET offered_revision=(SELECT trade_version FROM products WHERE id=?),target_revision=(SELECT trade_version FROM products WHERE id=?) WHERE id=?",offered,target,proposal);
                bind.accept(proposal);
                delivery(proposal);
                notice(proposal,right.sellerId(),"EXCHANGE_OFFERED","有人提出一件换一件的换物提案，请在24小时内查看并处理。接受前商品不被此提案占用，请以最新状态为准。");
                audit(actor,proposal,"EXCHANGE_PROPOSED","offered="+offered+"; target="+target);return proposal;
            }); } catch(RuntimeException failure) { cleanup.cleanupIfUnreferenced(copied);throw failure; }
        });
    }
    public record SetOffer(List<Long> give,List<Long> take,String message,String preference,int hours,Long previous,String key) {}

    private List<Map<String,Object>> items(long proposal) {
        return db.rows("SELECT * FROM exchange_snapshots WHERE proposal_id=? ORDER BY product_id",proposal);
    }
    private void parties(long a,long b) {
        if(a==b || !db.rows("SELECT 1 FROM chat_blocks WHERE (owner=? AND peer=?) OR (owner=? AND peer=?)",a,b,b,a).isEmpty())
            throw new ApiException(ErrorCode.FORBIDDEN);
        for(long user:List.of(a,b)) accounts.requireCapability(new AuthenticatedUser(user,"","",Set.of("USER")),"TRADING");
    }
    private Delivery checkItem(long p,long owner,long peer,Delivery mode,Long revision) {
        var item=eligible(p);
        if(item.sellerId()!=owner)throw new ApiException(ErrorCode.FORBIDDEN);
        var row=db.one("SELECT trade_version,intent_type,delivery_mode FROM products p WHERE p.id=? AND "+
            "(p.space_id IS NULL OR EXISTS(SELECT 1 FROM space_members m JOIN local_spaces l ON l.id=m.space_id WHERE l.active=1 AND m.state='JOINED' AND m.user_id=p.seller_id AND m.space_id=p.space_id)) AND "+
            com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(peer)+" AND "+
            com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(owner),p);
        if(!"EXCHANGE".equals(row.get("intent_type")) || revision!=null && revision!=id(row,"trade_version"))
            throw new ApiException(ErrorCode.CONFLICT,"商品已更新或不支持交换");
        return mode.and(row.get("delivery_mode"));
    }
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public long propose(AuthenticatedUser actor,SetOffer command) {
        String message=text(command.message(),2000);
        if(command.give()==null || command.take()==null || command.hours()<1 || command.hours()>72 ||
            command.preference()==null || !Set.of("ANY","MAIL","MEET").contains(command.preference()) ||
            command.key()==null || !command.key().matches("[0-9a-fA-F-]{36}"))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var productsToLock=new TreeSet<Long>();
        for(var side:List.of(command.give(),command.take())){
            if(side.isEmpty() || side.size()>5)throw new ApiException(ErrorCode.VALIDATION_ERROR);
            for(Long p:side)if(p==null || p<=0 || !productsToLock.add(p))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        }
        long offered=Collections.min(command.give()),target=Collections.min(command.take()),user=actor.id();
        return ReservationTransactionRetry.execute(()->{
            List<String> copied=new ArrayList<>();
            try{return tx.execute(status->{
                for(long p:productsToLock) products.lockById(p).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
                var prior=db.rows("SELECT * FROM exchange_proposals WHERE proposer_id=? AND idempotency_key=?",user,command.key());
                if(!prior.isEmpty()){
                    var old=prior.get(0);
                    var saved=items(id(old,"id"));
                    if(!message.equals(old.get("offer_message")) || !command.preference().equals(old.get("preference")) ||
                        id(old,"duration_hours")!=command.hours() || !Objects.equals(Objects.toString(old.get("previous_id")),Objects.toString(command.previous())) ||
                        saved.size()!=productsToLock.size() || saved.stream().anyMatch(s->!("TARGET".equals(s.get("side"))?command.take():command.give()).contains(id(s,"product_id"))))
                        throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);
                    return id(old,"id");
                }
                var left=eligible(offered);var right=eligible(target);
                long other=right.sellerId();
                parties(user,other);
                Delivery mode=Delivery.any().and(command.preference());
                for(long p:productsToLock){
                    boolean give=command.give().contains(p);
                    mode=checkItem(p,give?user:other,give?other:user,mode,null);
                }
                long proposal=ids.nextId(),chain=proposal,turn=1;
                if(command.previous()!=null){
                    var old=db.one("SELECT * FROM exchange_proposals WHERE id=? FOR UPDATE",command.previous());
                    if(id(old,"counterparty_id")!=user || id(old,"proposer_id")!=other)throw new ApiException(ErrorCode.FORBIDDEN);
                    requireOffered(old);
                    if(old.get("chain_id")==null || !db.now().isBefore(time(old,"expires_at")))throw new ApiException(ErrorCode.CONFLICT);
                    chain=id(old,"chain_id");turn=id(old,"turn")+1;
                    db.change("UPDATE exchange_proposals SET status='REJECTED' WHERE id=?",command.previous());
                }
                db.change("""
                    INSERT INTO exchange_proposals(id,proposer_id,counterparty_id,offered_product_id,target_product_id,offer_message,
                    expires_at,expected_offered_updated_at,expected_target_updated_at,idempotency_key,previous_id,chain_id,turn,preference,duration_hours)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,proposal,user,other,offered,target,message,db.now().plusHours(command.hours()),left.updatedAt(),right.updatedAt(),
                    command.key(),command.previous(),chain,turn,command.preference(),command.hours());
                for(long p:productsToLock)snapshot(proposal,p,command.give().contains(p)?"OFFERED":"TARGET",copied);
                db.change("UPDATE exchange_snapshots s JOIN products p ON p.id=s.product_id SET s.revision=p.trade_version,s.promised_mode=p.delivery_mode WHERE s.proposal_id=?",proposal);
                notice(proposal,other,"EXCHANGE_OFFERED","收到换物提案第 "+turn+" 版，请核对双方清单。");
                audit(actor,proposal,"EXCHANGE_PROPOSED","chain="+chain+", turn="+turn);
                return proposal;
            });}catch(RuntimeException failure){cleanup.cleanupIfUnreferenced(copied);throw failure;}
        });
    }
    private long acceptSet(Map<String,Object> row,AuthenticatedUser actor) {
        long proposal=id(row,"id"),a=id(row,"proposer_id"),b=id(row,"counterparty_id");
        parties(a,b);
        var list=items(proposal);
        if(list.size()<2 || list.size()>10)throw new ApiException(ErrorCode.CONFLICT);
        Delivery mode=Delivery.any().and(row.get("preference"));
        for(var s:list){
            long p=id(s,"product_id");
            boolean offered="OFFERED".equals(s.get("side"));
            mode=checkItem(p,offered?a:b,offered?b:a,mode,id(s,"revision"));
            waitlist.requirePriority(p,null,null);
        }
        long root=ids.nextId(),partner=ids.nextId();
        for(var s:list){
            long p=id(s,"product_id");
            long member=p==id(row,"target_product_id")?root:p==id(row,"offered_product_id")?partner:ids.nextId();
            boolean offered="OFFERED".equals(s.get("side"));
            leg(member,p,offered?b:a,offered?a:b,proposal,s.get("side").toString());
            db.change("UPDATE reservations SET delivery_mode=?,delivery_unknown=? WHERE id=?",mode.mode(),mode.unknown(),member);
            db.change("UPDATE exchange_snapshots SET leg_id=? WHERE id=?",member,id(s,"id"));
        }
        db.change("UPDATE exchange_proposals SET status='ACCEPTED',first_reservation_id=?,second_reservation_id=? WHERE id=?",root,partner,proposal);
        for(long user:List.of(a,b))notice(proposal,user,"EXCHANGE_ACCEPTED","已接受换物，共 "+list.size()+" 件。请按整组确认交接。");
        audit(actor,proposal,"EXCHANGE_ACCEPTED","root="+root+", items="+list.size());
        return root;
    }
    public PageResponse<Map<String,Object>> mine(AuthenticatedUser actor,int page,int size) {
        if(page<0 || page>100000 || size<1 || size>50)throw new ApiException(ErrorCode.VALIDATION_ERROR);
        long total=((Number)db.one("SELECT COUNT(*) AS total FROM exchange_proposals WHERE proposer_id=? OR counterparty_id=?",actor.id(),actor.id()).get("total")).longValue();
        return PageResponse.of(db.rows("SELECT e.*,p.title AS offered_title,q.title AS target_title FROM exchange_proposals e JOIN products p ON p.id=e.offered_product_id JOIN products q ON q.id=e.target_product_id WHERE e.proposer_id=? OR e.counterparty_id=? ORDER BY e.id DESC LIMIT ? OFFSET ?",actor.id(),actor.id(),size,page*size),page,size,total);
    }
    public Map<String,Object> detail(AuthenticatedUser actor,long proposal) {
        var row=db.one("SELECT * FROM exchange_proposals WHERE id=?",proposal);participant(actor,row);var result=new LinkedHashMap<>(row);
        var snapshots=db.rows("SELECT s.*,COALESCE(s.promised_mode,p.delivery_mode) delivery_mode FROM exchange_snapshots s JOIN exchange_proposals e ON e.id=s.proposal_id LEFT JOIN products p ON p.id=IF(s.side='OFFERED',e.offered_product_id,e.target_product_id) AND p.trade_version=IF(s.side='OFFERED',e.offered_revision,e.target_revision) WHERE s.proposal_id=? ORDER BY s.side,s.product_id",proposal);
        for(var snapshot:snapshots) {
            var list=db.rows("SELECT id,mime_type,sort_order FROM exchange_snapshot_images WHERE snapshot_id=? ORDER BY sort_order,id",id(snapshot,"id"));
            for(var image:list)image.put("image_url","/api/exchanges/"+proposal+"/snapshots/"+id(snapshot,"id")+"/images/"+id(image,"id")+"/content");
            snapshot.put("images",list);
        }
        if(row.get("chain_id")!=null){
            result.put("versions",db.rows("SELECT id,turn,status FROM exchange_proposals WHERE chain_id=? AND turn<=? ORDER BY turn DESC LIMIT 50",row.get("chain_id"),row.get("turn")));
            if(row.get("previous_id")!=null)result.put("previousItems",db.rows("SELECT product_id,title FROM exchange_snapshots WHERE proposal_id=?",row.get("previous_id")));
        }
        result.put("snapshots",snapshots);return result;
    }
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'TRADING')")
    public long accept(AuthenticatedUser actor,long proposal) {
        long accepted=ReservationTransactionRetry.execute(()->tx.execute(status -> {
            var row=lock(proposal);participant(actor,row);if(actor.id()!=id(row,"counterparty_id"))throw new ApiException(ErrorCode.FORBIDDEN);
            if("ACCEPTED".equals(row.get("status")))return id(row,"first_reservation_id");
            requireOffered(row);
            if(!db.now().isBefore(time(row,"expires_at"))) { db.change("UPDATE exchange_proposals SET status='EXPIRED' WHERE id=?",proposal);return 0L; }
            if(row.get("chain_id")!=null)return acceptSet(row,actor);
            var offered=eligible(id(row,"offered_product_id"));var target=eligible(id(row,"target_product_id"));
            db.one("SELECT p.id FROM products p WHERE p.id=? AND "+com.neighbortrade.module.product.domain.ProductVisibilityPolicy.scope(offered.sellerId()),id(row,"target_product_id"));
            if(offered.sellerId()!=id(row,"proposer_id") || target.sellerId()!=id(row,"counterparty_id") || !offered.updatedAt().equals(time(row,"expected_offered_updated_at")) || !target.updatedAt().equals(time(row,"expected_target_updated_at")))throw new ApiException(ErrorCode.CONFLICT,"A product changed; create a new proposal after reviewing current information");
            accounts.requireCapability(new AuthenticatedUser(id(row,"proposer_id"),"","",Set.of("USER")),"TRADING");
            for (long product : new TreeSet<>(List.of(offered.id(),target.id()))) waitlist.requirePriority(product,null,null);
            var modes=delivery(proposal);
            long first=ids.nextId(),second=ids.nextId();
            leg(first,target.id(),id(row,"proposer_id"),id(row,"counterparty_id"),proposal,"TARGET");
            leg(second,offered.id(),id(row,"counterparty_id"),id(row,"proposer_id"),proposal,"OFFERED");
            for(long leg:List.of(first,second)) db.change("UPDATE reservations SET delivery_mode=?,delivery_unknown=? WHERE id=?",modes.mode(),modes.unknown(),leg);
            db.change("UPDATE exchange_proposals SET status='ACCEPTED',first_reservation_id=?,second_reservation_id=? WHERE id=?",first,second,proposal);
            for(long user:List.of(id(row,"proposer_id"),id(row,"counterparty_id")))notice(proposal,user,"EXCHANGE_ACCEPTED","换物已由双方确认接受，两件商品同时占用。后续约定、取消与完成均按整笔换物处理。");
            audit(actor,proposal,"EXCHANGE_ACCEPTED","primaryReservation="+first+"; partnerReservation="+second);return first;
        }));
        if(accepted==0)throw new ApiException(ErrorCode.CONFLICT,"The exchange proposal expired");return accepted;
    }
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'FULFILLMENT')")
    public void finishOffer(AuthenticatedUser actor,long proposal,boolean withdraw) {
        boolean expired=ReservationTransactionRetry.execute(()->tx.execute(status -> {
            var row=lock(proposal);participant(actor,row);
            if(withdraw!=(actor.id()==id(row,"proposer_id")))throw new ApiException(ErrorCode.FORBIDDEN);
            String next=withdraw?"WITHDRAWN":"REJECTED";if(next.equals(row.get("status")))return false;requireOffered(row);
            boolean late=!db.now().isBefore(time(row,"expires_at"));db.change("UPDATE exchange_proposals SET status=? WHERE id=?",late?"EXPIRED":next,proposal);
            long other=actor.id()==id(row,"proposer_id")?id(row,"counterparty_id"):id(row,"proposer_id");
            notice(proposal,other,"EXCHANGE_"+(late?"EXPIRED":next),"换物提案已结束，请查看最新状态。此提案未占用商品。");audit(actor,proposal,"EXCHANGE_"+next,"proposal closed without reservation occupancy");return late;
        }));
        if(expired)throw new ApiException(ErrorCode.CONFLICT,"The exchange proposal expired");
    }
    public Long forReservation(AuthenticatedUser actor,long reservation) {
        var rows=db.rows("SELECT * FROM exchange_proposals WHERE first_reservation_id=? OR second_reservation_id=? OR id=(SELECT proposal_id FROM exchange_snapshots WHERE leg_id=?)",reservation,reservation,reservation);
        if(rows.isEmpty())return null;participant(actor,rows.get(0));return id(rows.get(0),"id");
    }
    public Image image(AuthenticatedUser actor,long proposal,long snapshot,long image) {
        participant(actor,db.one("SELECT * FROM exchange_proposals WHERE id=?",proposal));
        var row=db.one("SELECT i.* FROM exchange_snapshot_images i JOIN exchange_snapshots s ON s.id=i.snapshot_id WHERE i.id=? AND s.id=? AND s.proposal_id=?",image,snapshot,proposal);
        return new Image(storage.load("LOCAL",null,row.get("object_key").toString()).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND)).bytes(),row.get("mime_type").toString());
    }
    /** Only the proposal row is locked; this path never waits for a product/business lock. */
    public void expireOffers() {
        for(var head:db.rows("SELECT id FROM exchange_proposals WHERE status='OFFERED' AND expires_at<=UTC_TIMESTAMP(3) ORDER BY id LIMIT 50"))tx.executeWithoutResult(status->{
            long proposal=id(head,"id");
            if(db.change("UPDATE exchange_proposals SET status='EXPIRED' WHERE id=? AND status='OFFERED' AND expires_at<=UTC_TIMESTAMP(3)",proposal)==1) {
                var row=db.one("SELECT * FROM exchange_proposals WHERE id=?",proposal);
                for(long user:List.of(id(row,"proposer_id"),id(row,"counterparty_id")))notice(proposal,user,"EXCHANGE_EXPIRED","换物提案已过约定响应期。提案未被接受，没有因此占用商品。");
                audit(null,proposal,"EXCHANGE_EXPIRED","Offer response deadline reached; no product state changed");
            }
        });
    }
    private Map<String,Object> lock(long proposal) {
        var head=db.one("SELECT * FROM exchange_proposals WHERE id=?",proposal);for(var item:items(proposal)) products.lockById(id(item,"product_id")).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
        db.rows("SELECT id FROM reservations WHERE product_id IN (?,?) AND status IN ('PENDING','ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW') ORDER BY id FOR UPDATE",id(head,"offered_product_id"),id(head,"target_product_id"));
        var row=db.one("SELECT * FROM exchange_proposals WHERE id=? FOR UPDATE",proposal);
        if(!Objects.equals(head.get("offered_product_id"),row.get("offered_product_id")) || !Objects.equals(head.get("target_product_id"),row.get("target_product_id")))throw new IllegalStateException("Exchange product association changed");return row;
    }
    private void lockProducts(long first,long second) { for(long product:new TreeSet<>(List.of(first,second)))products.lockById(product).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND)); }
    private ProductReadRepository.ProductDetailRow eligible(long product) {
        var row=readProducts.findDetail(product).orElseThrow(()->new ApiException(ErrorCode.NOT_FOUND));
        if(row.auditStatus()!=AuditStatus.APPROVED || row.listingStatus()!=ListingStatus.LISTED || row.sellerStatus()!=com.neighbortrade.module.user.entity.UserStatus.ACTIVE || !row.categoryActive() || row.hasActiveReservation() || reservations.hasActiveReservation(product))throw new ApiException(ErrorCode.RESERVATION_PRODUCT_NOT_AVAILABLE);return row;
    }
    private void snapshot(long proposal,long product,String side,List<String> copied) {
        long snapshot=ids.nextId();
        db.change("INSERT INTO exchange_snapshots(id,proposal_id,side,product_id,seller_id,category_name,title,description,price,intent_type,exchange_terms,condition_code,defects,usage_description,repair_history,province_code,city_code,district_code,location_text) SELECT ?,?,?,p.id,p.seller_id,c.name,p.title,p.description,p.price,p.intent_type,p.exchange_terms,p.condition_code,p.defects,p.usage_description,p.repair_history,p.province_code,p.city_code,p.district_code,p.location_text FROM products p JOIN categories c ON c.id=p.category_id WHERE p.id=?",snapshot,proposal,side,product);
        for(var source:images.findByProductId(product)) {
            var copy=copier.copy(proposal,source,copied);long image=ids.nextId();
            db.change("INSERT INTO exchange_snapshot_images(id,snapshot_id,storage_provider,object_key,mime_type,file_size_bytes,width_px,height_px,sort_order) VALUES (?,?,'LOCAL',?,?,?,?,?,?)",image,snapshot,copy.objectKey(),copy.mimeType(),copy.fileSizeBytes(),copy.widthPx(),copy.heightPx(),copy.sortOrder());
            try { String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(storage.load("LOCAL",null,copy.objectKey()).orElseThrow().bytes()));audit(null,proposal,"EXCHANGE_SNAPSHOT_IMAGE_CAPTURED","imageId="+image+"; sha256="+hash); }
            catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        }
    }
    private Delivery delivery(long proposal) {
        var row=db.one("""
            SELECT a.delivery_mode AS a_mode,b.delivery_mode AS b_mode,COALESCE(d.delivery,'ANY') AS request_mode,
             (e.offered_revision IS NULL OR e.offered_revision=a.trade_version AND e.target_revision=b.trade_version) AS current_pair,
             (x.id IS NULL OR x.revision=d.revision) AS current_reply
            FROM exchange_proposals e JOIN products a ON a.id=e.offered_product_id JOIN products b ON b.id=e.target_product_id
            LEFT JOIN demand_replies x ON x.proposal_id=e.id LEFT JOIN demands d ON d.id=x.demand_id WHERE e.id=?
            """,proposal);
        if(id(row,"current_pair")==0 || id(row,"current_reply")==0)
            throw new ApiException(ErrorCode.CONFLICT,"商品或需求已更新，请查看新版本后重新提案");
        return Delivery.any().and(row.get("a_mode")).and(row.get("b_mode")).and(row.get("request_mode"));
    }

    private void leg(long reservation,long product,long buyer,long seller,long proposal,String side) {
        reservations.insert(reservation,product,buyer,seller,"完整换物提案 #"+proposal,db.now().plusHours(24));reservations.accept(reservation,"双方通过完整换物提案接受");long snapshot=ids.nextId();
        db.change("INSERT INTO reservation_snapshots(id,reservation_id,product_id,seller_id,category_name,title,description,price,intent_type,exchange_terms,condition_code,defects,usage_description,repair_history,province_code,city_code,district_code,location_text) SELECT ?,?,product_id,seller_id,category_name,title,description,price,intent_type,exchange_terms,condition_code,defects,usage_description,repair_history,province_code,city_code,district_code,location_text FROM exchange_snapshots WHERE proposal_id=? AND side=? AND product_id=?",snapshot,reservation,proposal,side,product);
        var original=db.one("SELECT id FROM exchange_snapshots WHERE proposal_id=? AND side=? AND product_id=?",proposal,side,product);
        for(var image:db.rows("SELECT * FROM exchange_snapshot_images WHERE snapshot_id=? ORDER BY sort_order,id",id(original,"id")))reservations.insertSnapshotImage(ids.nextId(),snapshot,"LOCAL",image.get("object_key").toString(),image.get("mime_type").toString(),((Number)image.get("file_size_bytes")).longValue(),((Number)image.get("width_px")).intValue(),((Number)image.get("height_px")).intValue(),((Number)image.get("sort_order")).intValue());
    }
    private void notice(long proposal,long user,String event,String content) { outbox.publishBusiness("EXCHANGE",proposal,user,event,"换物提案通知",content,"exchange:"+proposal+":"+event+":"+user); }
    private void audit(AuthenticatedUser actor,long proposal,String action,String summary) { db.change("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES (?,?,?,?,'EXCHANGE',?,?)",ids.nextId(),actor==null?"SYSTEM":"USER",actor==null?null:actor.id(),action,proposal,summary); }
    private static void participant(AuthenticatedUser actor,Map<String,Object> row) { if(actor==null || (actor.id()!=id(row,"proposer_id") && actor.id()!=id(row,"counterparty_id")))throw new ApiException(ErrorCode.FORBIDDEN); }
    private static void requireOffered(Map<String,Object> row) { if(!"OFFERED".equals(row.get("status")))throw new ApiException(ErrorCode.CONFLICT,"Exchange proposal is no longer awaiting a response"); }
    private static String text(String value,int max) { if(value==null || value.isBlank() || value.length()>max)throw new ApiException(ErrorCode.VALIDATION_ERROR);return value.strip(); }
    public record Image(byte[] bytes,String mimeType) { }
}
