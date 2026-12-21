package com.neighbortrade.module.negotiation;

import com.neighbortrade.support.CompletedTradeFixture;
import com.neighbortrade.common.exception.ApiException;
import java.util.*;
import java.util.concurrent.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import static org.assertj.core.api.Assertions.*;
import static com.neighbortrade.module.negotiation.TradingStore.*;
import static com.neighbortrade.module.negotiation.NegotiationService.Command;

class TradingIntegrationTest extends CompletedTradeFixture {
    @Autowired NegotiationService service;
    @BeforeEach void sale(){
        jdbc.update("DELETE FROM reservations WHERE id=?",reservation);
        jdbc.update("UPDATE products SET price=500,negotiable=1,bundle_offer=1 WHERE id=?",product);
    }
    @AfterEach void dispose() throws Exception {
        adminSql("DROP TRIGGER IF EXISTS nt_offer_reject");
        for(long thread:jdbc.queryForList("SELECT id FROM chat_threads WHERE a=? OR b=? OR a=? OR b=?",Long.class,buyer,buyer,seller,seller)){
            jdbc.update("DELETE FROM chat_events WHERE thread_id=?",thread);
            jdbc.update("DELETE FROM chat_messages WHERE thread_id=? ORDER BY seq DESC",thread);
            jdbc.update("DELETE FROM chat_members WHERE thread_id=?",thread);
            jdbc.update("DELETE FROM chat_threads WHERE id=?",thread);
        }
        for(long offer:jdbc.queryForList("SELECT id FROM negotiations WHERE seller=?",Long.class,seller)){
            cleanNotices("NEGOTIATION",offer);
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='NEGOTIATION' AND business_id=?",offer);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='NEGOTIATION' AND business_id=?",offer);
            for(String table:List.of("offer_commands","offer_rounds","negotiation_items"))jdbc.update("DELETE FROM "+table+" WHERE deal_id=?",offer);
            jdbc.update("DELETE FROM negotiations WHERE id=?",offer);
        }
        for(long demand:jdbc.queryForList("SELECT id FROM demands WHERE owner_id=?",Long.class,buyer)){
            cleanNotices("DEMAND",demand);
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='DEMAND' AND business_id=?",demand);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='DEMAND' AND business_id=?",demand);
            jdbc.update("DELETE FROM demand_history WHERE demand_id=?",demand);
            jdbc.update("DELETE FROM demand_replies WHERE demand_id=?",demand);
            jdbc.update("DELETE FROM demands WHERE id=?",demand);
        }
        for(long trade:jdbc.queryForList("SELECT id FROM reservations WHERE seller_id=? ORDER BY id",Long.class,seller)){
            cleanNotices("RESERVATION",trade);
            jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='RESERVATION' AND business_id=?",trade);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='RESERVATION' AND business_id=?",trade);
            jdbc.update("DELETE FROM reservation_bundle_items WHERE bundle_id=?",trade);
            jdbc.update("DELETE FROM reservation_bundles WHERE id=?",trade);
            jdbc.update("DELETE FROM reservation_snapshots WHERE reservation_id=?",trade);
            jdbc.update("DELETE FROM reservations WHERE id=?",trade);
        }
        jdbc.update("DELETE FROM products WHERE category_id=? AND id<>?",category,product);
    }
    Command open(String money,Long... products){
        return new Command(UUID.randomUUID(),List.of(products),Collections.nCopies(products.length,1L),null,0,0,"OPEN",new BigDecimal(money),30,"test");
    }
    Command action(int turn,String type,String money){
        return new Command(UUID.randomUUID(),null,null,null,turn,turn,type,money==null?null:new BigDecimal(money),null,null);
    }
    long start(long user){return id(service.command(user,null,open("400",product)),"id");}
    Map<String,Object> act(long who,long deal,int turn,String type,String amount){return service.command(who,deal,action(turn,type,amount));}
    int occupied(){return count("SELECT COUNT(*) FROM reservations WHERE active_product_id=?",product);}
    void rejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable task){assertThatThrownBy(task).isInstanceOf(ApiException.class);}
    @Test void fullOffer(){
        long deal=start(buyer);
        assertThat(occupied()).isZero();
        act(seller,deal,1,"COUNTER","470");
        act(buyer,deal,2,"COUNTER","430");
        act(seller,deal,3,"COUNTER","450");
        var cmd=action(4,"ACCEPT",null);
        var done=service.command(buyer,deal,cmd);
        assertThat(done.get("state")).isEqualTo("ACCEPTED");
        assertThat(service.command(buyer,deal,cmd).get("trade_id")).isEqualTo(done.get("trade_id"));
        assertThat(occupied()).isOne();
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE id=? AND status='ACCEPTED'",id(done,"trade_id"))).isOne();
        assertThat(count("SELECT COUNT(*) FROM products WHERE id=? AND price=500",product)).isOne();
        assertThat(count("SELECT COUNT(*) FROM negotiation_items WHERE deal_id=? AND final_price=450",deal)).isOne();
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE deal_id=?",deal)).isEqualTo(5);
        assertThat(count("SELECT COUNT(*) FROM scheduled_tasks WHERE business_id=?",id(done,"trade_id"))).isZero();
        runDue();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND delivery_status='SENT'",deal)).isEqualTo(2);
    }
    @Test void control(){
        long deal=start(buyer);
        rejected(()->start(buyer));rejected(()->service.detail(outsider,deal));
        rejected(()->act(buyer,deal,1,"ACCEPT",null));rejected(()->act(outsider,deal,1,"REJECT",null));
        rejected(()->act(seller,deal,1,"WITHDRAW",null));rejected(()->act(seller,deal,1,"COUNTER","400"));
        act(seller,deal,1,"COUNTER","470");
        rejected(()->act(seller,deal,1,"ACCEPT",null));rejected(()->act(buyer,deal,2,"COUNTER","399"));
        act(seller,deal,2,"WITHDRAW",null);
        rejected(()->act(buyer,deal,2,"ACCEPT",null));assertThat(occupied()).isZero();
    }
    @Test void validation(){
        for(String amount:List.of("0","-1","500","501","1.111"))rejected(()->service.command(buyer,null,open(amount,product)));
        rejected(()->start(seller));
        jdbc.update("UPDATE products SET min_offer=420 WHERE id=?",product);
        rejected(()->start(buyer));
        jdbc.update("UPDATE products SET min_offer=NULL,negotiable=0,bundle_offer=0 WHERE id=?",product);
        rejected(()->start(buyer));
    }
    @Test void concurrentBuyers() throws Exception{
        long a=start(buyer),b=start(outsider);
        var results=race(()->act(seller,a,1,"ACCEPT",null),()->act(seller,b,1,"ACCEPT",null));
        assertThat(results.stream().filter(Map.class::isInstance).count()).isOne();
        assertThat(occupied()).isOne();
        assertThat(count("SELECT COUNT(*) FROM negotiations WHERE seller=? AND state='ACCEPTED'",seller)).isOne();
        assertThat(count("SELECT COUNT(*) FROM negotiation_items WHERE product_id=? AND trade_leg IS NOT NULL",product)).isOne();
    }

    @Autowired DemandService demands;
    @Autowired TradeReceiptService receipts;
    @Autowired com.neighbortrade.module.product.engagement.SellerAnalyticsService analytics;
    long item(int price,boolean flexible){
        long id=ids.nextId();
        jdbc.update("""
          INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,province_code,city_code,district_code,
             location_text,audit_status,listing_status,intent_type,negotiable,bundle_offer)
          VALUES (?,?,?,'测试商品','Details',?,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED',?,?,?)
          """,id,seller,category,price,price==0?"GIFT":"SALE",flexible,flexible);
        return id;
    }
    @Test void utcCohortBoundaries(){
        long d=start(buyer);
        for(int days:List.of(7,30)){
            jdbc.update("UPDATE negotiations SET created=UTC_DATE()-INTERVAL ? DAY WHERE id=?",days-1,d);
            assertThat(id(analytics.offers(seller,null,days),"sessions")).isOne();
            jdbc.update("UPDATE negotiations SET created=created-INTERVAL 1000 MICROSECOND WHERE id=?",d);
            assertThat(id(analytics.offers(seller,null,days),"sessions")).isZero();
        }
    }
    @Test void receiptAndStatistics() throws Exception{
        long deal=start(buyer);
        var done=act(seller,deal,1,"ACCEPT",null);
        long trade=id(done,"trade_id");
        var r=receipts.get(actor(buyer),trade);
        assertThat(r.amount()).isEqualByComparingTo("400");
        assertThat(r.events()).hasSize(2);
        rejected(()->receipts.get(actor(outsider),trade));
        var bytes=ReceiptPdf.render(r);
        try(var pdf=org.apache.pdfbox.Loader.loadPDF(bytes)){
            var text=new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
            assertThat(text).contains("交易确认单","400.00","不代表平台已收款");
        }
        assertThat(id(analytics.offers(seller,null,7),"accepted")).isOne();
        assertThat(id(analytics.offers(seller,product,30),"completed")).isZero();
        rejected(()->analytics.offers(outsider,product,7));
        for(String tab:List.of("mine","waiting","history","received","soon","accepted","todo","all")){
            var filter=new NegotiationService.Filters(tab,"ACCEPTED","Completion",BigDecimal.ZERO,new BigDecimal("500"),
               java.time.LocalDate.now().minusDays(2),java.time.LocalDate.now().plusDays(1),"amount",product,0);
            assertThat(service.list(buyer,filter).content()).hasSize(Set.of("mine","history","accepted","all").contains(tab)?1:0);
        }
    }
    @Test void bundle(){
        long fixed=item(80,false),gift=item(0,false),p=item(100,true),q=item(20,true);
        rejected(()->service.command(buyer,null,open("75",product,fixed)));
        rejected(()->service.command(buyer,null,open("100",product,product)));
        var deal=service.command(buyer,null,open("520.01",q,p,product,fixed,gift));
        var done=act(seller,id(deal,"id"),1,"ACCEPT",null);
        var r=receipts.get(actor(buyer),id(done,"trade_id"));
        assertThat(r.lines()).hasSize(5);
        assertThat(r.amount()).isEqualByComparingTo("520.01");
        assertThat(count("SELECT COUNT(*) FROM negotiation_items WHERE product_id=? AND final_price=80",fixed)).isOne();
        assertThat(count("SELECT COUNT(*) FROM negotiation_items WHERE product_id=? AND final_price=0",gift)).isOne();
    }
    @Test void takeover(){
        long deal=start(buyer);
        var direct=reservationService.create(actor(outsider),product,null);
        assertThat(direct.summary().status()).isEqualTo("PENDING");
        rejected(()->act(seller,deal,1,"ACCEPT",null));
        assertThat(service.detail(buyer,deal).get("state")).isEqualTo("INVALIDATED");
        assertThat(occupied()).isOne();
    }
    @Test void expiry(){
        long deal=start(buyer);
        jdbc.update("UPDATE negotiations SET expires=UTC_TIMESTAMP(3) WHERE id=?",deal);
        rejected(()->act(seller,deal,1,"ACCEPT",null));
        assertThat(service.detail(buyer,deal).get("state")).isEqualTo("EXPIRED");
        assertThat(occupied()).isZero();
    }
    @Test void fallback() throws Exception{
        long deal=start(buyer);
        adminSql("CREATE TRIGGER nt_offer_reject BEFORE UPDATE ON negotiation_items FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='rollback'");
        assertThatThrownBy(()->act(seller,deal,1,"ACCEPT",null)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(occupied()).isZero();
        assertThat(count("SELECT COUNT(*) FROM reservation_snapshots WHERE product_id=?",product)).isZero();
        assertThat(count("SELECT COUNT(*) FROM chat_messages WHERE deal_id=?",deal)).isOne();
        assertThat(service.detail(buyer,deal).get("state")).isEqualTo("ACTIVE");
    }
    @Test void selective(){
        var cmd=open("440",product);
        long deal=id(service.command(buyer,null,cmd),"id");
        assertThat(id(service.command(buyer,null,cmd),"id")).isEqualTo(deal);
        rejected(()->service.command(buyer,null,new Command(cmd.request(),List.of(product),List.of(1L),null,0,0,"OPEN",BigDecimal.ONE,30,null)));
        assertThat(service.pending(seller)).isOne();
        assertThat(act(seller,deal,1,"REJECT",null).get("state")).isEqualTo("REJECTED");
        long other=start(buyer);
        assertThat(act(buyer,other,1,"CLOSE",null).get("state")).isEqualTo("CLOSED");
    }
    @Test void competingActions() throws Exception{
        long deal=start(buyer);
        var pair=race(()->act(seller,deal,1,"ACCEPT",null),()->act(buyer,deal,1,"WITHDRAW",null));
        assertThat(pair.stream().filter(Map.class::isInstance).count()).isOne();
        assertThat(occupied()).isEqualTo("ACCEPTED".equals(service.detail(buyer,deal).get("state"))?1:0);
    }
    @Test void overlap() throws Exception{
        long a=item(150,true),b=item(200,true);
        long x=id(service.command(buyer,null,open("550",a,product)),"id");
        long y=id(service.command(outsider,null,open("550",product,b)),"id");
        var pair=race(()->act(seller,x,1,"ACCEPT",null),()->act(seller,y,1,"ACCEPT",null));
        assertThat(pair.stream().filter(Map.class::isInstance).count()).isOne();
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE seller_id=? AND active_product_id IS NOT NULL",seller)).isEqualTo(2);
    }
    @Test void duplicateAccept() throws Exception{
        long d=start(buyer);var cmd=action(1,"ACCEPT",null);
        var both=race(()->service.command(seller,d,cmd).get("trade_id"),()->service.command(seller,d,cmd).get("trade_id"));
        assertThat(both.get(0)).isInstanceOf(Number.class).isEqualTo(both.get(1));
        assertThat(occupied()).isOne();
    }
    @Test void cap(){
        long d=start(buyer);
        for(int i=1;i<10;i++)act(i%2==1?seller:buyer,d,i,"COUNTER",String.valueOf(i%2==1?500-i:400+i));
        rejected(()->act(buyer,d,10,"COUNTER","415"));
        assertThat(act(buyer,d,10,"ACCEPT",null).get("state")).isEqualTo("ACCEPTED");
    }
    DemandService.Draft draft(){
        return new DemandService.Draft(null,0,"BUY","求购键盘",category,"求购描述","键盘","","GOOD","310000","310100","","MEET",null,new BigDecimal("600"),1,null,7,null,false);
    }
    void doDemand(long user,long d,String action,int revision,Long p){
        var u=user==outsider?new com.neighbortrade.security.authentication.AuthenticatedUser(user,"staff","staff",Set.of("AUDITOR")):actor(user);
        demands.act(u,d,new DemandService.Action(action,revision,"test",p,null));
    }
    @Test void conflictingModesRejectForgedResponseAndBundle() {
        long d=demands.save(actor(buyer),draft());
        doDemand(buyer,d,"SUBMIT",1,null);
        doDemand(outsider,d,"APPROVE",2,null);
        jdbc.update("UPDATE products SET delivery_mode='MAIL' WHERE id=?",product);
        assertThat(demands.options(seller,d)).isEmpty();
        rejected(()->doDemand(seller,d,"RESPOND",3,product));
        long second=item(80,true);
        jdbc.update("UPDATE products SET delivery_mode='MEET' WHERE id=?",second);
        rejected(()->service.command(buyer,null,open("510",product,second)));
        assertThat(occupied()).isZero();
        assertThat(count("SELECT COUNT(*) FROM demand_replies WHERE demand_id=?",d)).isZero();
    }

    @Test void tiedPricesRemainScopedUnderInsertion(){
        try {
            jdbc.update("INSERT INTO listing_prices(product_id,revision,price,published) WITH RECURSIVE s(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM s WHERE n<237) SELECT ?,n,n,'2025-01-01' FROM s",product);
            assertThat(service.priceHistory(buyer,product,null,50).total()).isZero();
            rejected(()->service.priceHistory(buyer,product,50L,50));
            rejected(()->service.priceHistory(seller,product,null,101));
            var page=service.priceHistory(seller,product,null,37);
            assertThat(page.total()).isEqualTo(237);
            jdbc.update("INSERT INTO listing_prices(product_id,revision,price) VALUES(?,238,238)",product);
            long expected=237;
            while(true){
                for(var row:page.content()) assertThat(id(row,"revision")).isEqualTo(expected--);
                if(page.nextCursor()==null) break;
                page=service.priceHistory(seller,product,Long.valueOf(page.nextCursor()),37);
            }
            assertThat(expected).isZero();
        } finally {jdbc.update("DELETE FROM listing_prices WHERE product_id=?",product);}
    }
    @Test void publishRespond(){
        long d=demands.save(actor(buyer),draft());
        rejected(()->demands.detail(actor(seller),d));
        doDemand(buyer,d,"SUBMIT",1,null);rejected(()->doDemand(buyer,d,"APPROVE",2,null));
        doDemand(outsider,d,"APPROVE",2,null);
        assertThat(demands.detail(null,d).get("state")).isEqualTo("PUBLISHED");
        assertThat(demands.options(seller,d)).hasSize(1);
        doDemand(seller,d,"RESPOND",3,product);doDemand(seller,d,"RESPOND",3,product);
        assertThat(count("SELECT COUNT(*) FROM demand_replies WHERE demand_id=?",d)).isOne();
        long reply=jdbc.queryForObject("SELECT id FROM demand_replies WHERE demand_id=?",Long.class,d);
        rejected(()->demands.convert(actor(seller),reply));
        assertThat(demands.replies(actor(seller),d,null,1).total()).isOne();
        assertThat(demands.replies(actor(outsider),d,null,1).total()).isZero();
        rejected(()->demands.replies(actor(outsider),d,reply,1));
        var converted=demands.convert(actor(buyer),reply);
        var proof=receipts.get(actor(seller),id(converted,"trade_id"));
        assertThat(proof.deliveryUnknown()).isTrue();
        assertThat(proof.deliveryMode()).isEqualTo("MEET");
        assertThat(converted).containsKey("trade_id");
        assertThat(id(demands.detail(actor(buyer),d),"remaining")).isZero();
        assertThat(occupied()).isOne();
    }
    @Test void demandAudit(){
        long d=demands.save(actor(buyer),draft());
        doDemand(buyer,d,"SUBMIT",1,null);doDemand(outsider,d,"REFUSE",2,null);
        doDemand(buyer,d,"SUBMIT",3,null);doDemand(outsider,d,"APPROVE",4,null);
        var filter=new DemandService.Query("hall","BUY","键盘",category,"310000","310100","GOOD","MEET",BigDecimal.ONE,new BigDecimal("800"),"due",0);
        assertThat(demands.list(null,filter).content()).hasSize(1);
        doDemand(seller,d,"REPORT",5,null);doDemand(outsider,d,"DISMISS",5,null);
        doDemand(buyer,d,"PAUSE",5,null);rejected(()->doDemand(seller,d,"RESPOND",6,product));
        doDemand(buyer,d,"CLOSE",6,null);assertThat(demands.list(null,filter).content()).isEmpty();
    }
    @Test void tenBidders() throws Exception {
        List<Long> bidders=new ArrayList<>();
        for(int i=0;i<10;i++) bidders.add(user());
        var offers=measure("open",bidders,this::start);
        assertThat(offers).hasSize(10).doesNotContainNull();
        assertThat(occupied()).isZero();
        var results=measure("accept",offers,d->id(act(seller,d,1,"ACCEPT",null),"trade_id"));
        assertThat(results.stream().filter(Objects::nonNull).count()).isOne();
        assertThat(occupied()).isOne();
        assertThat(count("SELECT COUNT(*) FROM negotiation_items WHERE product_id=? AND final_price=400",product)).isOne();
        assertThat(count("SELECT COUNT(*) FROM reservation_snapshots WHERE reservation_id=?",results.stream().filter(Objects::nonNull).findFirst().orElseThrow())).isOne();
        assertThat(count("SELECT COUNT(*) FROM negotiations WHERE seller=? AND state='ACCEPTED'",seller)).isOne();
        assertThat(count("SELECT COUNT(*) FROM chat_messages m JOIN negotiations d ON d.id=m.deal_id WHERE d.seller=?",seller)).isEqualTo(20);
        assertThat(count("SELECT COUNT(*) FROM notifications n JOIN negotiations d ON d.id=n.business_id WHERE d.seller=? AND n.notification_type='OFFER_ACCEPTED'",seller)).isEqualTo(2);
    }
    private List<Long> measure(String label,List<Long> input,java.util.function.Function<Long,Long> fn) throws Exception{
        var pool=Executors.newFixedThreadPool(input.size());
        var gate=new CyclicBarrier(input.size());
        var timings=new ConcurrentLinkedQueue<Long>();
        try{
            var futures=input.stream().map(value->pool.submit(()->{
                gate.await(15,TimeUnit.SECONDS);
                long start=System.nanoTime();
                try{return fn.apply(value);}
                catch(ApiException ex){if(!ex.getErrorCode().name().equals("CONFLICT"))throw ex;return null;}
                finally{timings.add(TimeUnit.NANOSECONDS.toMicros(System.nanoTime()-start));}
            })).toList();
            var results=new ArrayList<Long>();
            for(var f:futures)results.add(f.get(30,TimeUnit.SECONDS));
            System.out.println("V13_PERF "+label+" us "+timings.stream().sorted().toList());
            return results;
        }finally{pool.shutdownNow();}
    }
    @Test void directAgainstAgreement() throws Exception{
        long deal=start(buyer);
        var both=race(()->act(seller,deal,1,"ACCEPT",null),()->reservationService.create(actor(outsider),product,null));
        assertThat(both.stream().filter(ApiException.class::isInstance).count()).isOne();
        assertThat(occupied()).isOne();
    }
    @Test void waitingBuyerHasPriority(){
        long deal=start(buyer), entry=ids.nextId();
        jdbc.update("INSERT INTO reservation_waitlist(id,product_id,buyer_id,status,offered_until) VALUES (?,?,?,'OFFERED',DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 5 MINUTE))",entry,product,outsider);
        try{
            rejected(()->act(seller,deal,1,"ACCEPT",null));
            assertThat(occupied()).isZero();
        }finally{jdbc.update("DELETE FROM reservation_waitlist WHERE id=?",entry);}
    }
    @Test void expireBatch(){
        for(int i=0;i<12;i++)start(user());
        jdbc.update("UPDATE negotiations SET expires=UTC_TIMESTAMP(3) WHERE seller=?",seller);
        jdbc.update("UPDATE scheduled_tasks t JOIN negotiations n ON t.business_id=n.id SET t.scheduled_at=UTC_TIMESTAMP(3) WHERE n.seller=? AND t.task_type='OFFER_EXPIRY'",seller);
        runDue();runDue();
        assertThat(count("SELECT COUNT(*) FROM negotiations WHERE seller=? AND state='EXPIRED'",seller)).isEqualTo(12);
        assertThat(occupied()).isZero();
    }
    @Test void thousandRows(){
        List<Long> keys=new ArrayList<>();
        for(int i=0;i<1001;i++)keys.add(ids.nextId());
        try{
            jdbc.batchUpdate("""
                INSERT INTO negotiations(id,buyer,seller,products_key,state,turn,original,latest,recipient,expires,deadline)
                VALUES(?,?,?,?,'REJECTED',1,500,400,?,UTC_TIMESTAMP(),UTC_TIMESTAMP())
                """,keys,100,(ps,k)->{ps.setLong(1,k);ps.setLong(2,buyer);ps.setLong(3,seller);ps.setString(4,""+product);ps.setLong(5,seller);});
            jdbc.batchUpdate("INSERT INTO negotiation_items(deal_id,product_id,revision,title,price) VALUES(?,?,1,'批量样例',500)",keys,100,(ps,k)->{ps.setLong(1,k);ps.setLong(2,product);});
            jdbc.batchUpdate("INSERT INTO offer_rounds(deal_id,turn,author,amount,sent,expires,state) VALUES(?,1,?,400,UTC_TIMESTAMP(),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 HOUR),'REJECTED')",keys,100,(ps,k)->{ps.setLong(1,k);ps.setLong(2,buyer);});
            jdbc.batchUpdate("""
                INSERT INTO demands(id,owner_id,kind,state,title,category_id,details,delivery,quantity,budget_max,expires)
                VALUES(?,?,'BUY','PUBLISHED','批量样例',?,'批量筛选验证','ANY',1,800,DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 DAY))
                """,keys,100,(ps,k)->{ps.setLong(1,k);ps.setLong(2,buyer);ps.setLong(3,category);});
            for(String label:List.of("offers","demands")){
                List<Long> times=new ArrayList<>();
                for(int i=0;i<20;i++){
                    long begin=System.nanoTime();
                    var page=label.equals("offers")?service.list(buyer,new NegotiationService.Filters("history",null,null,null,null,null,null,null,product,50)):
                        demands.list(null,new DemandService.Query("hall","BUY","批量",category,null,null,null,null,null,null,null,50));
                    times.add(TimeUnit.NANOSECONDS.toMicros(System.nanoTime()-begin));
                    assertThat(page.totalElements()).isEqualTo(1001);assertThat(page.content()).hasSize(1);
                }
                System.out.println("V13_PERF "+label+" us "+times.stream().sorted().toList());
            }
        }finally{
            jdbc.update("DELETE FROM demands WHERE owner_id=? AND category_id=?",buyer,category);
            for(String table:List.of("offer_rounds","negotiation_items"))
                jdbc.update("DELETE i FROM "+table+" i JOIN negotiations d ON d.id=i.deal_id WHERE d.seller=?",seller);
            jdbc.update("DELETE FROM negotiations WHERE seller=?",seller);
        }
    }
}
