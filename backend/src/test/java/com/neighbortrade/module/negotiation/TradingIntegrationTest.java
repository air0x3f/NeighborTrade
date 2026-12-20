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
}
