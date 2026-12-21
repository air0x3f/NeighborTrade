package com.neighbortrade.integration;

import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.reservation.service.*;
import com.neighbortrade.support.CompletedTradeFixture;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class SwapSetTest extends CompletedTradeFixture {
    @Autowired ExchangeService exchange;
    @Autowired ExchangeCoordination groups;
    @Autowired SwapMatcher matcher;

    private long item(long owner){
        long id=ids.nextId();
        jdbc.update("""
            INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,province_code,city_code,
              district_code,location_text,audit_status,listing_status,intent_type,exchange_terms,delivery_mode)
            VALUES(?,?,?,?,'Fixture exchange product',12,'GOOD','310000','310100','310101','公开点','APPROVED','LISTED','EXCHANGE','换物测试','MEET')
            """,id,owner,category,owner==buyer?"键盘":"耳机");
        return id;
    }
    private ExchangeService.SetOffer offer(List<Long> a,List<Long> b,Long previous){
        return new ExchangeService.SetOffer(a,b,"核对后交换","MEET",24,previous,UUID.randomUUID().toString());
    }
    private SwapMatcher.Wish want(long product,String key,long version){
        return new SwapMatcher.Wish(List.of(product),List.of(category),key,key,"310100",3,"MEET",1,true,false,true,true,null,version);
    }
    @AfterEach void clearSets(){
        for(long u:List.of(buyer,seller)){
            jdbc.update("DELETE FROM swap_feedback WHERE user_id=?",u);
            jdbc.update("DELETE FROM swap_choices WHERE user_id=?",u);
            jdbc.update("DELETE FROM swap_wishes WHERE user_id=?",u);
        }
        for(long e:jdbc.queryForList("SELECT id FROM exchange_proposals WHERE proposer_id IN (?,?) ORDER BY turn DESC",Long.class,buyer,seller)){
            cleanNotices("EXCHANGE",e);
            jdbc.update("DELETE FROM audit_logs WHERE business_type='EXCHANGE' AND business_id=?",e);
            jdbc.update("DELETE FROM exchange_snapshots WHERE proposal_id=?",e);
            jdbc.update("DELETE FROM exchange_proposals WHERE id=?",e);
        }
        for(long r:jdbc.queryForList("SELECT r.id FROM reservations r JOIN products p ON r.product_id=p.id WHERE p.category_id=? AND r.id<>?",Long.class,category,reservation)){
            jdbc.update("DELETE FROM reservation_snapshots WHERE reservation_id=?",r);
            jdbc.update("DELETE FROM reservations WHERE id=?",r);
        }
        jdbc.update("DELETE FROM products WHERE category_id=? AND id<>?",category,product);
    }
    @Test void matching(){
        long a=item(buyer),b=item(seller);
        assertThat(matcher.stock(buyer,seller,Long.MAX_VALUE)).hasSize(1);
        assertThat(matcher.mine(buyer)).isEmpty();
        matcher.save(buyer,want(a,"耳机",0));
        assertThat(matcher.matches(buyer,0).cards()).isEmpty();
        matcher.save(seller,want(b,"键盘",0));
        var rows=matcher.matches(buyer,0).cards();
        assertThat(rows).hasSize(1);
        var c=rows.get(0);
        assertThat(c.mutual()).isTrue();
        assertThat(c.score()).isEqualTo(90);
        assertThat(c.reason()).contains("键盘","耳机","面交");
        assertThat(matcher.matches(buyer,0).cards()).isEqualTo(rows);
        assertThat(matcher.valid(buyer,"match:"+c.fingerprint())).isTrue();
        matcher.decide(buyer,c.fingerprint(),"SAVE",0);
        assertThat(matcher.matches(buyer,0).cards().get(0).saved()).isTrue();
        matcher.decide(buyer,c.fingerprint(),"IGNORE",0);
        assertThat(matcher.matches(buyer,0).cards()).isEmpty();
        matcher.save(buyer,want(a,"鼠标",1));
        assertThat(matcher.matches(buyer,0).cards().get(0).mutual()).isFalse();
        assertThatThrownBy(()->matcher.save(buyer,want(a,"鼠标",1))).isInstanceOf(ApiException.class);
        jdbc.update("UPDATE products SET trade_version=trade_version+1 WHERE id=?",a);
        assertThat(matcher.matches(buyer,0).cards()).isEmpty();
    }
    @Test void limitsAndRevision(){
        var a=List.of(item(buyer),item(buyer),item(buyer),item(buyer),item(buyer));
        long b=item(seller);
        var request=offer(a,List.of(b),null);
        long e=exchange.propose(actor(buyer),request);
        assertThat(exchange.propose(actor(buyer),request)).isEqualTo(e);
        assertThatThrownBy(()->exchange.propose(actor(buyer),offer(List.of(b,b),a,null))).isInstanceOf(ApiException.class);
        var six=new ArrayList<>(a);six.add(item(buyer));
        assertThatThrownBy(()->exchange.propose(actor(buyer),offer(six,List.of(b),null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->exchange.propose(actor(outsider),offer(a,List.of(b),null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->exchange.propose(actor(buyer),offer(a,List.of(product),null))).isInstanceOf(ApiException.class);
        long next=exchange.propose(actor(seller),offer(List.of(b),a,e));
        assertThatThrownBy(()->exchange.accept(actor(seller),e)).isInstanceOf(ApiException.class);
        assertThat(exchange.detail(actor(buyer),next)).containsKeys("versions","previousItems");
        long root=exchange.accept(actor(buyer),next);
        assertThat(exchange.accept(actor(buyer),next)).isEqualTo(root);
        assertThat(count("SELECT count(leg_id) FROM exchange_snapshots WHERE proposal_id=?",next)).isEqualTo(6);
        for(long leg:jdbc.queryForList("SELECT leg_id FROM exchange_snapshots WHERE proposal_id=?",Long.class,next)){
            assertThat(exchange.forReservation(actor(buyer),leg)).isEqualTo(next);
            if(leg!=root)assertThatThrownBy(()->groups.requirePrimary(leg)).isInstanceOf(ApiException.class);
        }
    }
    @Test void reverseOverlap() throws Exception{
        long a=item(buyer),b=item(seller);
        long first=exchange.propose(actor(buyer),offer(List.of(a,item(buyer)),List.of(b),null));
        long second=exchange.propose(actor(seller),offer(List.of(b,item(seller)),List.of(a),null));
        var result=race(()->exchange.accept(actor(seller),first),()->exchange.accept(actor(buyer),second));
        assertThat(result.stream().filter(Long.class::isInstance).count()).isOne();
        assertThat(count("SELECT COUNT(*) FROM reservations r JOIN products p ON p.id=r.product_id WHERE p.category_id=? AND r.active_product_id IS NOT NULL",category)).isEqualTo(4);
    }
    @Test void concurrentCounter() throws Exception{
        long a=item(buyer),b=item(seller);
        long e=exchange.propose(actor(buyer),offer(List.of(a),List.of(b),null));
        var r=race(()->exchange.propose(actor(seller),offer(List.of(b),List.of(a),e)),()->exchange.accept(actor(seller),e));
        assertThat(r.stream().filter(Long.class::isInstance).count()).isOne();
    }
    @Test void subscriptionAndBlocking(){
        long a=item(buyer),b=item(seller);
        matcher.save(buyer,want(a,"耳机",0));
        matcher.save(seller,want(b,"键盘",0));
        var card=matcher.matches(buyer,0).cards().get(0);
        var w=want(a,"耳机",1);
        matcher.save(buyer,new SwapMatcher.Wish(w.products(),w.categories(),w.keywords(),"","",0,"ANY",1,true,true,true,false,null,1));
        assertThat(matcher.valid(buyer,"match:"+card.fingerprint())).isFalse();
        jdbc.update("INSERT INTO chat_blocks(owner,peer) VALUES(?,?)",seller,buyer);
        try{
            assertThat(matcher.matches(buyer,0).cards()).isEmpty();
            assertThat(matcher.stock(buyer,seller,Long.MAX_VALUE)).isEmpty();
            assertThatThrownBy(()->exchange.propose(actor(buyer),offer(List.of(a),List.of(b),null))).isInstanceOf(ApiException.class);
        }finally{jdbc.update("DELETE FROM chat_blocks WHERE owner=?",seller);}
        matcher.save(buyer,new SwapMatcher.Wish(List.of(),List.of(),"","","",0,"ANY",1,false,false,false,false,null,2));
        assertThat(matcher.matches(seller,0).cards()).isEmpty();
    }
    @Test void wrongVersionOrExpired(){
        long a=item(buyer),b=item(seller);
        var req=offer(List.of(a),List.of(b),null);
        long e=exchange.propose(actor(buyer),req);
        assertThatThrownBy(()->exchange.propose(actor(buyer),new ExchangeService.SetOffer(req.give(),req.take(),"other","MEET",24,null,req.key()))).isInstanceOf(ApiException.class);
        jdbc.update("UPDATE exchange_proposals SET expires_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 SECOND) WHERE id=?",e);
        assertThatThrownBy(()->exchange.accept(actor(seller),e)).isInstanceOf(ApiException.class);
        assertThat(exchange.detail(actor(buyer),e)).containsEntry("status","EXPIRED");
        long v=exchange.propose(actor(buyer),offer(List.of(a),List.of(b),null));
        jdbc.update("UPDATE products SET trade_version=trade_version+1 WHERE id=?",a);
        assertThatThrownBy(()->exchange.accept(actor(seller),v)).isInstanceOf(ApiException.class);
        var results=raceUnchecked(v);
        assertThat(results.stream().filter(Boolean.class::isInstance).count()).isOne();
        assertThat(count("SELECT COUNT(*) FROM exchange_snapshots WHERE proposal_id=? AND leg_id IS NOT NULL",v)).isZero();
    }
    private List<Object> raceUnchecked(long v){
        try{return race(()->{exchange.finishOffer(actor(buyer),v,true);return true;},()->{exchange.accept(actor(seller),v);return true;});}
        catch(Exception e){throw new AssertionError(e);}
    }
    @Test void failedCopyLeavesNoSet(){
        long a=item(buyer),b=item(seller);
        jdbc.update("""
            INSERT INTO product_images(id,product_id,storage_provider,object_key,mime_type,file_size_bytes,width_px,height_px,sort_order,is_cover)
            VALUES(?,?,'LOCAL',?,'image/png',100,24,24,0,1)
            """,ids.nextId(),b,"products/"+b+"/"+UUID.randomUUID()+".png");
        try{
            assertThatThrownBy(()->exchange.propose(actor(buyer),offer(List.of(a),List.of(b),null))).isInstanceOf(RuntimeException.class);
            assertThat(count("SELECT count(*) FROM exchange_snapshots WHERE product_id=?",a)).isZero();
            assertThat(count("SELECT count(*) FROM exchange_proposals WHERE proposer_id=?",buyer)).isZero();
        }finally{jdbc.update("DELETE FROM product_images WHERE product_id=?",b);}
    }
    @Test void quantityAndHardRequirements(){
        long a=item(buyer),b=item(seller),c=item(seller);
        matcher.save(buyer,new SwapMatcher.Wish(List.of(a),List.of(),"耳机","蓝牙","",3,"ANY",2,true,false,true,true,null,0));
        matcher.save(seller,new SwapMatcher.Wish(List.of(b,c),List.of(),"键盘","","",3,"MEET",1,true,true,true,true,null,0));
        var match=matcher.matches(buyer,0).cards().get(0);
        assertThat(match.take()).containsExactlyInAnyOrder(b,c);
        assertThat(match.mutual()).isTrue();
        matcher.save(seller,new SwapMatcher.Wish(List.of(b,c),List.of(),"键盘","","",5,"MEET",1,true,true,true,true,null,1));
        assertThat(matcher.matches(buyer,0).cards()).isEmpty();
        matcher.save(seller,new SwapMatcher.Wish(List.of(b,c),List.of(),"键盘","","",1,"MAIL",1,true,true,true,true,null,2));
        assertThat(matcher.matches(buyer,0).cards()).isEmpty();
        assertThatThrownBy(()->matcher.save(buyer,want(b,"键盘",1))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->matcher.save(buyer,new SwapMatcher.Wish(List.of(a),List.of(),"","","",0,"ANY",1,true,false,true,true,null,1))).isInstanceOf(ApiException.class);
    }
    @Test
    @org.springframework.transaction.annotation.Transactional
    void labelledPopulation(){
        long a=item(buyer);
        matcher.save(buyer,want(a,"耳机",0));
        long low=ids.nextId()-900000000L;
        long high=low+999;
        try{
            jdbc.update("""
                INSERT INTO users(id,username,email,password_hash,display_name,status)
                WITH RECURSIVE seq(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM seq WHERE n<999)
                SELECT ?+n,CONCAT('sw',?+n),CONCAT('sw',?+n,'@example.com'),'fixture','测试','ACTIVE' FROM seq
                """,low,low,low);
            jdbc.update("""
                INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,province_code,city_code,
                  district_code,location_text,audit_status,listing_status,intent_type,exchange_terms,delivery_mode)
                SELECT id,id,?,IF(MOD(id-?,2)=0,'耳机','鼠标'),'批量演示',12,'GOOD','310000','310100','310101','公开点',
                  'APPROVED','LISTED','EXCHANGE','键盘','MEET' FROM users WHERE id BETWEEN ? AND ?
                """,category,low,low,high);
            jdbc.update("""
                INSERT INTO swap_wishes(user_id,revision,enabled,notify_me,criteria)
                SELECT u.id,1,1,0,JSON_SET(w.criteria,'$.keywords','键盘','$.products',JSON_ARRAY(u.id))
                FROM users u JOIN swap_wishes w ON w.user_id=? WHERE u.id BETWEEN ? AND ?
                """,buyer,low,high);
            jdbc.update("INSERT INTO swap_choices SELECT seller_id,id,trade_version FROM products WHERE category_id=? AND id BETWEEN ? AND ?",category,low,high);
            long cursor=0,start=System.nanoTime();
            Set<Long> seen=new HashSet<>();int pages=0,hits=0;
            do{
                var batch=matcher.matches(buyer,cursor);
                assertThat(batch.scanned()).isLessThanOrEqualTo(100);
                assertThat(batch.cards()).hasSize(100);
                for(var c:batch.cards()){
                    assertThat(seen.add(c.peer())).isTrue();
                    assertThat(c.mutual()).isEqualTo((c.peer()-low)%2==0);
                    if(c.mutual())hits++;
                }
                pages++;cursor=batch.next();
            }while(cursor>0 && pages<11);
            assertThat(pages).isEqualTo(10);
            assertThat(hits).isEqualTo(500);
            assertThat(seen).hasSize(1000);
            System.out.println("V15 labelled=1000 mutual=500 oneWay=500 pages=10 elapsed_ms="+(System.nanoTime()-start)/1000000);
            System.out.println("V15 PLAN "+jdbc.queryForList("EXPLAIN SELECT user_id FROM swap_wishes WHERE enabled=1 AND user_id>? AND user_id<>? ORDER BY user_id LIMIT 101",low,buyer));
        }finally{
            jdbc.update("DELETE FROM swap_choices WHERE user_id BETWEEN ? AND ?",low,high);
            jdbc.update("DELETE FROM swap_wishes WHERE user_id BETWEEN ? AND ?",low,high);
            jdbc.update("DELETE FROM products WHERE category_id=? AND id BETWEEN ? AND ?",category,low,high);
            jdbc.update("DELETE FROM users WHERE id BETWEEN ? AND ? AND username=CONCAT('sw',id)",low,high);
        }
    }
    @Test void controlledReminderAndExpiry(){
        long a=item(buyer),b=item(seller),space=ids.nextId(),demand=ids.nextId();
        jdbc.update("INSERT INTO local_spaces(id,name,kind,area,description,lat,lng,active) VALUES(?,'样例','CAMPUS','样例','测试',31,121,1)",space);
        for(long u:List.of(buyer,seller))jdbc.update("INSERT INTO space_members(space_id,user_id,state) VALUES(?,?,'JOINED')",space,u);
        jdbc.update("UPDATE products SET space_id=?,members_only=1 WHERE id=?",space,b);
        try{
            jdbc.update("""
                INSERT INTO demands(id,owner_id,kind,state,title,category_id,details,delivery,quantity,offered_id,offered_version,expires)
                SELECT ?,seller_id,'SWAP','PUBLISHED','耳机',category_id,'测试','MEET',1,id,trade_version,DATE_ADD(UTC_TIMESTAMP(3),INTERVAL 1 DAY)
                FROM products WHERE id=?
                """,demand,a);
            matcher.save(buyer,new SwapMatcher.Wish(List.of(a),List.of(),"耳机","","",1,"MEET",1,true,false,true,true,demand,0));
            matcher.save(seller,want(b,"键盘",0));
            var c=matcher.matches(buyer,0).cards().get(0);
            assertThat(matcher.valid(buyer,"match:"+c.fingerprint())).isTrue();
            org.springframework.test.util.ReflectionTestUtils.setField(matcher,"enabled",true);
            matcher.remind();
            jdbc.update("UPDATE swap_wishes SET next_scan=UTC_TIMESTAMP(3) WHERE user_id IN (?,?)",buyer,seller);
            matcher.remind();
            assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='SWAP_MATCH'",buyer)).isOne();
            jdbc.update("UPDATE space_members SET state='LEFT' WHERE space_id=? AND user_id=?",space,buyer);
            runDue();
            assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='SWAP_MATCH' AND delivery_status='FAILED'",buyer)).isOne();
            assertThat(matcher.matches(buyer,0).cards()).isEmpty();
            jdbc.update("UPDATE space_members SET state='JOINED' WHERE space_id=?",space);
            assertThat(matcher.matches(buyer,0).cards()).hasSize(1);
            jdbc.update("UPDATE demands SET expires=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 SECOND) WHERE id=?",demand);
            assertThat(matcher.matches(buyer,0).cards()).isEmpty();
        }finally{
            org.springframework.test.util.ReflectionTestUtils.setField(matcher,"enabled",false);
            cleanNotices("EXCHANGE",buyer);cleanNotices("EXCHANGE",seller);
            jdbc.update("UPDATE swap_wishes SET demand_id=NULL WHERE user_id=?",buyer);
            jdbc.update("DELETE FROM demands WHERE id=?",demand);
            jdbc.update("UPDATE products SET members_only=0,space_id=NULL WHERE id=?",b);
            jdbc.update("DELETE FROM space_members WHERE space_id=?",space);
            jdbc.update("DELETE FROM local_spaces WHERE id=?",space);
        }
    }
}
