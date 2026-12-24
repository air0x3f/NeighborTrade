package com.neighbortrade.module.operations;

import com.fasterxml.jackson.databind.node.*;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class OperationsIntegrationTest {
    @Autowired OperationsService service;
    @Autowired OperationsMetrics metrics;
    @Autowired OperationsExport exports;
    @Autowired OperationsController http;
    @Autowired JdbcTemplate db;
    long seq(){return ThreadLocalRandom.current().nextLong(100000000000L,999999999999L);}
    AuthenticatedUser actor(String role){
        long id=seq();
        db.update("INSERT INTO users(id,username,password_hash,display_name,email) VALUES(?,?,?,?,?)",id,"ops"+id,"x".repeat(60),"演示",id+"@example.invalid");
        db.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE role_code=?",id,role);
        return new AuthenticatedUser(id,"ops"+id,"演示",Set.of(role));
    }
    ObjectNode cmd(String action,long id,long version){
        return JsonNodeFactory.instance.objectNode().put("key",UUID.randomUUID().toString()).put("action",action).put("id",id).put("version",version);
    }
    ObjectNode draft(String kind){
        return cmd("SAVE",0,0).put("kind",kind).put("title","验证"+seq()).put("body","规则")
                .put("start",Instant.now().minusSeconds(30).toString()).put("end",Instant.now().plusSeconds(300).toString()).put("audience","ALL");
    }
    @Test @Transactional void permissionsAndExports(){
        var admin=actor("ADMIN");var op=actor("OPERATOR");var user=actor("USER");var auditor=actor("AUDITOR");
        var day=LocalDate.now(ZoneOffset.UTC).minusDays(10);
        var f=new OperationsMetrics.Filter(day,day,null,null,null);
        assertThrows(ApiException.class,()->metrics.board(user,f));
        assertThrows(ApiException.class,()->http.queue(op));
        assertThrows(ApiException.class,()->http.health(auditor));
        assertThrows(ApiException.class,()->service.categories(op,0));
        assertThrows(ApiException.class,()->service.reports(op,true,0));
        assertThrows(ApiException.class,()->exports.create(op,f,"csv",UUID.randomUUID()));
        assertThrows(ApiException.class,()->new OperationsMetrics.Filter(day.minusDays(31),day,null,null,"SALE"));
        assertNotNull(http.health(op));assertNotNull(http.queue(auditor));assertNotNull(http.queue(admin));
        assertNotNull(http.board(op,f));
        var empty=metrics.board(admin,new OperationsMetrics.Filter(day,day,seq(),null,"GIFT")).current();
        assertNull(empty.values().get("amount"));
        assertEquals("暂无可比数据",empty.values().get("completionRate"));
        for(String format:List.of("csv","xlsx")){
            UUID key=UUID.randomUUID();
            assertEquals(key.toString(),exports.create(admin,f,format,key));
            assertEquals(key.toString(),exports.create(admin,f,format,key));
            assertThrows(ApiException.class,()->exports.download(op,key));
            assertThrows(ApiException.class,()->exports.download(actor("ADMIN"),key));
            assertTrue(exports.download(admin,key).getBody().length>200);
            UUID expired=UUID.randomUUID();
            db.update("INSERT INTO ops_downloads VALUES(?,?,UTC_TIMESTAMP()-INTERVAL 1 SECOND,'expired',?,'test')",expired.toString(),admin.id(),format);
            assertThrows(ApiException.class,()->exports.download(admin,expired));
            exports.purge();
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM ops_downloads WHERE ticket=?",Integer.class,expired.toString()));
            assertTrue(exports.download(admin,key).getBody().length>200);
        }
    }
    @Test void escaping(){
        for(String s:List.of(" =1\n2","+1","-1","@1","\t1","\r1"))assertEquals("'"+s,OperationsExport.safe(s));
        assertEquals("书",OperationsExport.safe("书"));
        assertThrows(ApiException.class,()->OperationsExport.file(Collections.nCopies(201,List.of("x")),true));
    }
    @Test @Transactional void reportReview(){
        var a=actor("ADMIN");var b=actor("ADMIN");var u=actor("USER");var target=actor("USER");
        var r=cmd("REPORT",target.id(),0).put("kind","USER").put("reason","描述");
        long id=service.execute(u,r);
        assertEquals(id,service.execute(u,r));
        var reordered=r.deepCopy();
        reordered.set("action",reordered.remove("action"));
        assertEquals(id,service.execute(u,reordered));
        assertThrows(ApiException.class,()->service.execute(u,r.deepCopy().put("reason","修改")));
        assertThrows(ApiException.class,()->service.execute(u,r.deepCopy().put("key",UUID.randomUUID().toString())));
        assertTrue(service.reports(target,false,0).isEmpty());
        assertNull(service.reports(a,true,0).get(0).get("reason"));
        service.execute(a,cmd("CLAIM",id,1));
        assertThrows(ApiException.class,()->service.execute(b,cmd("CLAIM",id,1)));
        service.execute(a,cmd("TRANSFER",id,2).put("to",b.id()));
        service.execute(b,cmd("DECIDE",id,3).put("reason","初审"));
        service.execute(u,cmd("APPEAL",id,4).put("reason","补充"));
        assertThrows(ApiException.class,()->service.execute(b,cmd("CLAIM",id,5)));
        service.execute(a,cmd("CLAIM",id,5));
        service.execute(a,cmd("DECIDE",id,6).put("reason","复审"));
        assertEquals("复审",service.reports(u,false,0).get(0).get("finalNote"));
    }
    @Test @Transactional void catalog(){
        var a=actor("ADMIN");
        long version=((Number)service.categories(a,0).get("revision")).longValue();
        var create=cmd("CATEGORY",0,version).put("name","分类"+seq()).put("active",true);
        long id=service.execute(a,create);
        var child=cmd("CATEGORY",0,version+1).put("name","子类"+seq()).put("parentId",id).put("active",true);
        long sub=service.execute(a,child);
        var edit=cmd("CATEGORY",id,version+2).put("name","调整"+seq()).put("active",false);
        assertThrows(ApiException.class,()->service.execute(a,edit));
        assertThrows(ApiException.class,()->service.execute(a,edit.deepCopy().put("active",true).put("parentId",sub)));
        assertEquals(sub,service.execute(a,edit.put("id",sub)));
    }
    @Test @Transactional void publication(){
        var a=actor("OPERATOR");var u=actor("USER");
        long id=service.execute(a,draft("NOTICE").put("weight",999));
        assertThrows(ApiException.class,()->service.execute(u,cmd("PUBLISH",id,1)));
        service.execute(a,cmd("PUBLISH",id,1));
        assertFalse(service.contentList(a,0).isEmpty());
        assertFalse(service.feed(null,0,"NOTICE").isEmpty());
        service.execute(u,cmd("READ",id,2));
        assertTrue(service.feed(u,0,"NOTICE").stream().anyMatch(r->"READ".equals(r.get("participation"))));
        service.execute(a,cmd("WITHDRAW",id,2));
        assertTrue(service.feed(u,0,"ALL").stream().noneMatch(r->String.valueOf(id).equals(r.get("id"))));
    }
    @Test void competingMembers() throws Exception {
        var a=actor("OPERATOR");var users=List.of(actor("USER"),actor("USER"));
        long s=seq(),p=seq();
        db.update("INSERT INTO local_spaces(id,name,kind,area,description,lat,lng,active) VALUES(?,'测试','SCHOOL','片区','描述',30,120,1)",s);
        db.update("INSERT INTO public_spots(id,space_id,name,location,opens,closes,accessibility,active) VALUES(?,?,'公共点','大厅','09:00','16:00','通道',1)",p,s);
        for(var user:users)db.update("INSERT INTO space_members(space_id,user_id,state) VALUES(?,?,'JOINED')",s,user.id());
        long id=service.execute(a,draft("EVENT").put("capacity",1).put("spaceId",s).put("spotId",p));
        service.execute(a,cmd("PUBLISH",id,1));
        var barrier=new CyclicBarrier(2);
        var pool=Executors.newFixedThreadPool(2);
        try{
            var futures=users.stream().map(u->pool.submit(()->{
                barrier.await(10,TimeUnit.SECONDS);
                try{service.execute(u,cmd("JOIN",id,2));return u;}catch(ApiException denied){return null;}
            })).toList();
            var winners=new ArrayList<AuthenticatedUser>();
            for(var f:futures){var winner=f.get(20,TimeUnit.SECONDS);if(winner!=null)winners.add(winner);}
            assertEquals(1,winners.size());
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM ops_participation WHERE content_id=? AND state='JOINED'",Integer.class,id));
            service.execute(winners.get(0),cmd("LEAVE",id,2).put("mine",1));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM ops_participation WHERE content_id=? AND state='JOINED'",Integer.class,id));
        }finally{pool.shutdownNow();}
    }
    @Test @Transactional void revokedOwnerCannotReuseLiveTicketsEvenWithStalePrincipal(){
        var admin=actor("ADMIN");
        var day=LocalDate.now(ZoneOffset.UTC).minusDays(1);
        var filter=new OperationsMetrics.Filter(day,day,null,null,"ALL");
        var keys=List.of(UUID.randomUUID(),UUID.randomUUID());
        for(int i=0;i<keys.size();i++){
            var key=keys.get(i);
            exports.create(admin,filter,i==0?"csv":"xlsx",key);
            assertTrue(exports.download(admin,key).getBody().length>200);
        }
        assertEquals(1,db.update("DELETE FROM user_roles WHERE user_id=? AND role_id=(SELECT id FROM roles WHERE role_code='ADMIN')",admin.id()));
        for(var key:keys){
            assertThrows(ApiException.class,()->exports.download(admin,key));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM ops_downloads WHERE ticket=? AND actor=? AND expires>UTC_TIMESTAMP(3)",Integer.class,key.toString(),admin.id()));
        }
    }

    // Synthetic historical facts in a rollback-only test, no edits to live records or clocks.
    @Test @Transactional void shanghaiBoundaryAndMatureCohorts(){
        var admin=actor("ADMIN");
        long seller=actor("USER").id(),buyer=actor("USER").id(),other=actor("USER").id();
        var day=LocalDate.of(2005,4,10);
        var midnight=day.plusDays(1).atStartOfDay().minusHours(8);
        for(int i=0;i<6;i++){
            long p=seq(),r=seq();
            long user=i<3?buyer:other;
            var created=midnight.minusHours(4).plusMinutes(i);
            var closed=i<3?midnight.minusNanos(1000000):midnight.plusHours(i==5?168:0);
            db.update("""
                INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                province_code,city_code,district_code,location_text) VALUES(?,?,1105,'fixture','fixture',10,'GOOD','310000','310100','310101','test')
                """,p,seller);
            db.update("""
                INSERT INTO reservations(id,product_id,buyer_id,seller_id,status,created_at,respond_by_at,accepted_at,closed_at)
                VALUES(?,?,?,?,'COMPLETED',?,?,?,?)
                """,r,p,user,seller,created,created.plusDays(1),created.plusMinutes(1),closed);
            db.update("""
                INSERT INTO reservation_snapshots(id,reservation_id,product_id,seller_id,category_name,title,description,price,
                condition_code,province_code,city_code,district_code,location_text,intent_type)
                VALUES(?,?,?,?,'图书','fixture','fixture',10,'GOOD','310000','310100','310101','test','SALE')
                """,seq(),r,p,seller);
            if(i==0){
                long deal=seq();
                db.update("""
                    INSERT INTO negotiations(id,state,turn,seller,recipient,products_key,latest,expires,deadline,buyer,original,trade_id,created)
                    VALUES(?,'ACCEPTED',1,?,?,?,8.25,?,?,?,10,?,?)
                    """,deal,seller,seller,String.valueOf(p),created.plusHours(1),created.plusDays(1),buyer,r,created.minusMinutes(10));
                db.update("INSERT INTO negotiation_items(deal_id,product_id,revision,title,price,final_price,trade_leg) VALUES(?,?,1,'fixture',10,8.25,?)",deal,p,r);
                long later=seq();
                db.update("""
                    INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                    province_code,city_code,district_code,location_text) VALUES(?,?,1105,'later','fixture',10,'GOOD','310000','310100','310101','test')
                    """,later,seller);
                db.update("INSERT INTO reservations(id,product_id,buyer_id,seller_id,created_at,respond_by_at) VALUES(?,?,?,?,?,?)",
                        seq(),later,buyer,seller,created.plusDays(1),created.plusDays(2));
            }
            if(i==1){
                long demand=seq();
                db.update("""
                    INSERT INTO demands(id,owner_id,title,state,quantity,kind,expires,details,delivery,category_id,budget_max,published)
                    VALUES(?,?,'fixture','FULFILLED',1,'BUY',?,'fixture','MEET',1105,20,?)
                    """,demand,buyer,created.plusDays(1),created.minusMinutes(10));
                db.update("""
                    INSERT INTO demand_replies(id,product_id,product_version,responder,revision,state,demand_id,trade_id)
                    VALUES(?,?,1,?,1,'LINKED',?,?)
                    """,seq(),p,seller,demand,r);
            }
        }
        var result=metrics.board(admin,new OperationsMetrics.Filter(day,day,null,null,"ALL")).current();
        var values=result.values();
        assertEquals(6,OperationsService.id(values,"reservations"));
        assertEquals(3,OperationsService.id(values,"completed"));
        assertEquals("28.25",values.get("amount").toString());
        assertEquals("83.33%",values.get("completionRate"));
        assertEquals("50.00%",values.get("retentionRate"));
        assertEquals("100.00%",values.get("inquiryRate"));
        assertEquals("100.00%",values.get("demandRate"));
        assertEquals(day.toString(),result.days().get(0).get("dayKey"));
        var next=metrics.board(admin,new OperationsMetrics.Filter(day.plusDays(1),day.plusDays(1),null,null,"ALL"));
        assertEquals(2,OperationsService.id(next.current().values(),"completed"));
        assertTrue(next.current().days().isEmpty());
        assertEquals(values,next.previous().values());
    }
}
