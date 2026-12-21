package com.neighbortrade.module.product;

import com.neighbortrade.support.CompletedTradeFixture;
import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

class SpaceIntegrationTest extends CompletedTradeFixture {
    @Autowired ObjectMapper mapper;
    long space;
    String admin;
    String base="/api/spaces";
    @BeforeEach void directory() throws Exception {
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,3)",outsider);
        admin="Bearer "+jwt.createAccessToken(outsider,Set.of("ADMIN"));
        space=send(admin,"",details(true,0),200).path("id").asLong();
    }
    Map<String,Object> details(boolean enabled,int revision){
        var d=new HashMap<String,Object>();if(space!=0)d.put("id",space);
        d.put("name","测试校区");d.put("area","示例");d.put("kind","CAMPUS");d.put("description","示例数据");
        d.put("lat",0);d.put("lng",180);d.put("active",enabled);d.put("revision",revision);return d;
    }
    JsonNode send(String token,String suffix,Object body,int expected)throws Exception{
        var res=mvc.perform(post(base+suffix).header("Authorization",token).contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsBytes(body))).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(expected);
        return mapper.readTree(res.getContentAsByteArray()).path("data");
    }
    void change(String action,int rev,int expected)throws Exception{
        boolean staff=Set.of("ALLOW","DENY","VERIFY","DECLINE").contains(action);
        var body=new HashMap<String,Object>();body.put("action",action);body.put("revision",rev);
        if(staff)body.put("target",seller);
        if("PROVE".equals(action))body.put("evidence","fictional_demo");
        send(staff?admin:token(seller),"/"+space+"/membership",body,expected);
    }
    @AfterEach void removeLocalFixtures(){
        jdbc.update("UPDATE products SET members_only=0,space_id=NULL,graduation_until=NULL WHERE id=?",product);
        jdbc.update("DELETE FROM products WHERE space_id=?",space);
        jdbc.update("DELETE FROM space_actions WHERE actor IN (?,?)",seller,outsider);
        jdbc.update("DELETE FROM space_members WHERE space_id=?",space);
        jdbc.update("DELETE FROM public_spots WHERE space_id=?",space);
        jdbc.update("DELETE FROM local_spaces WHERE id=?",space);
    }
    @Test void separateReviewAndEraseEvidence()throws Exception{
        send(token(seller),"",details(false,1),403);
        int rev=0;
        for(String action:List.of("APPLY","WITHDRAW","APPLY","DENY","APPLY","ALLOW","PREFER","PROVE","DECLINE","PROVE","VERIFY","REVOKE","EXIT")){
            change(action,rev++,200);
            if(!action.equals("PROVE"))assertThat(count("SELECT COUNT(*) FROM space_members WHERE evidence IS NOT NULL AND space_id=?",space)).isZero();
            if(action.equals("PROVE"))assertThat(mvc.perform(get(base+"/requests").header("Authorization",admin)).andReturn().getResponse().getContentAsString()).contains("fictional_demo");
            if(action.equals("ALLOW"))assertThat(count("SELECT COUNT(*) FROM space_members WHERE space_id=? AND verification='NONE'",space)).isOne();
        }
        change("APPLY",0,409);
        change("BAD",rev,400);
        change("APPLY",rev,200);
        send(admin,"",details(false,1),200);
        change("ALLOW",rev+1,409);
    }
    @Test void publicSpotsAndMembershipOnlyOnEnabledDirectory()throws Exception{
        change("APPLY",0,200);change("ALLOW",1,200);
        var spot=new HashMap<String,Object>(Map.of("spaceId",space,"active",true,"opens","08:00","closes","19:00","location","入口","accessibility","坡道","name","示例"));
        long point=send(admin,"/spots",spot,200).path("id").asLong();
        assertThat(mvc.perform(get(base+"/spots?space="+space)).andReturn().getResponse().getContentAsString()).contains(Long.toString(point));
        spot.put("id",point);spot.put("revision",1);spot.put("active",false);
        send(admin,"/spots",spot,200);send(admin,"/spots",spot,409);
        assertThat(mvc.perform(get(base+"/spots?space="+space)).andReturn().getResponse().getContentAsString()).doesNotContain(Long.toString(point));
        jdbc.update("UPDATE products SET space_id=?,members_only=1,graduation_until=UTC_TIMESTAMP()+INTERVAL 1 DAY WHERE id=?",space,product);
        String path=base+"/nearby?space="+space+"&graduation=true";
        assertThat(near(path,null)).isEmpty();
        assertThat(near(path,token(seller))).hasSize(1);
        assertThat(near(path,token(buyer))).isEmpty();
        send(admin,"",details(false,1),200);
        assertThat(near(path,token(seller))).isEmpty();
    }
    List<Long> near(String path,String token)throws Exception{
        var req=get(path);if(token!=null)req.header("Authorization",token);
        var r=mvc.perform(req).andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        var ids=new ArrayList<Long>();mapper.readTree(r.getContentAsByteArray()).path("data").forEach(row->ids.add(row.path("id").asLong()));
        return ids;
    }
    @Test void paginationAcrossDatelineWithRepeatedCentres() throws Exception {
        var list=new ArrayList<Object[]>();
        for(int i=0;i<1001;i++)list.add(new Object[]{ids.nextId(),space,product});
        jdbc.batchUpdate("""
          INSERT INTO products(id,space_id,seller_id,category_id,title,description,price,condition_code,province_code,city_code,district_code,location_text,audit_status,listing_status,published_at)
          SELECT ?,?,seller_id,category_id,title,description,price,condition_code,province_code,city_code,district_code,location_text,'APPROVED','LISTED','2026-01-01' FROM products WHERE id=?
          """,list);
        String path=base+"/nearby?lat=0&lng=-179.999&radius=1&space="+space;
        var first=near(path,null);
        assertThat(first).hasSize(21);
        assertThat(near(path+"&page=1",null).get(0)).isEqualTo(first.get(20));
        assertThat(near(path+"&page=50",null)).hasSize(1);
        assertThat(near(path.replace("-179.999","-179.98"),null)).isEmpty();
        assertThat(near(path+"&gift=true",null)).isEmpty();
        assertThat(near(path+"&category="+category,null)).isEqualTo(first);
    }
    @Autowired com.neighbortrade.module.product.repository.ProductWriteRepository products;
    @Test void listAndExpiryAreAuthoritative()throws Exception{
        for(String role:List.of(admin,token(seller),"")){
            var req=get(base+"?q=测试&kind=CAMPUS");
            if(!role.isEmpty())req.header("Authorization",role);
            assertThat(mvc.perform(req).andReturn().getResponse().getStatus()).isEqualTo(200);
        }
        for(String q:List.of("lat=0","lng=0","lat=91&lng=0","lat=0&lng=181","radius=7","page=-1","page=100001"))
            assertThat(mvc.perform(get(base+"/nearby?"+q)).andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(near(base+"/nearby?unknown=true&category="+category,null)).containsExactly(product);
        var now=java.time.Instant.now();
        assertThatThrownBy(()->products.assignSpace(product,seller,space,true,null)).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
        change("APPLY",0,200);change("ALLOW",1,200);
        for(var at:List.of(now.minusSeconds(5),now.plusSeconds(91L*86400)))
            assertThatThrownBy(()->products.assignSpace(product,seller,space,false,at)).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
        assertThatThrownBy(()->products.assignSpace(product,seller,0L,true,null)).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
        assertThatThrownBy(()->products.assignSpace(product,seller,null,false,now.plusSeconds(60))).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
        products.assignSpace(product,seller,space,false,now.plusSeconds(3600));
        String url=base+"/nearby?lat=0&lng=-180&space="+space+"&graduation=true";
        assertThat(near(url,null)).containsExactly(product);
        jdbc.update("UPDATE products SET graduation_until=UTC_TIMESTAMP()-INTERVAL 1 SECOND WHERE id=?",product);
        assertThat(near(url,null)).isEmpty();
        products.assignSpace(product,seller,space,false,null);
        products.assignSpace(product,seller,0L,false,null);
        assertThat(near(base+"/nearby?unknown=true&category="+category,null)).containsExactly(product);
    }
    @Test void invalidIdentityMaterialAndReviewConflict()throws Exception{
        change("PREFER",0,409);change("APPLY",1,409);
        change("APPLY",0,200);
        send(token(seller),"/"+space+"/membership",Map.of("action","ALLOW","target",seller),403);
        send(admin,"/"+space+"/membership",Map.of("action","ALLOW","target",outsider),403);
        send(admin,"/"+space+"/membership",Map.of("action","ALLOW"),403);
        send(token(seller),"/"+space+"/membership",Map.of("action","APPLY","target",buyer),403);
        change("PROVE",1,409);change("ALLOW",1,200);
        change("VERIFY",2,409);
        send(token(seller),"/"+space+"/membership",Map.of("action","PROVE","revision",2),409);
        send(token(seller),"/"+space+"/membership",Map.of("action","PROVE","revision",2,"evidence","not allowed"),409);
        change("PROVE",2,200);change("PROVE",3,409);
        change("EXIT",3,200);
        assertThat(count("SELECT COUNT(*) FROM space_members WHERE space_id=? AND evidence IS NOT NULL",space)).isZero();
    }
    @Test void spotSnapshotSurvivesClosureAndAlertsBothParties()throws Exception{
        var spot=new HashMap<String,Object>(Map.of("spaceId",space,"active",true,"opens","08:00","closes","19:00","location","入口","accessibility","坡道","name","示例"));
        long point=send(admin,"/spots",spot,200).path("id").asLong();
        try{
            var at=java.time.Instant.parse("2027-01-10T03:00:00Z");
            var request=new com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest(0,"IN_PERSON",at,null,null,null,null,null,at.plusSeconds(900),point);
            var row=agreements.create(actor(buyer),reservation,request);
            agreements.confirm(actor(buyer),row.id());agreements.confirm(actor(seller),row.id());
            assertThat(arrangementRows.spotId(row.id())).isEqualTo(point);
            spot.put("id",point);spot.put("revision",1);spot.put("closedUntil","2027-01-11T00:00:00Z");
            send(admin,"/spots",spot,200);
            assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='SPOT_CHANGED'",reservation)).isEqualTo(2);
            assertThat(arrangementRows.find(row.id()).orElseThrow().terms().handoverLocation()).contains("入口");
            assertThatThrownBy(()->arrangementRows.snapshot(point,java.time.LocalDateTime.ofInstant(at,java.time.ZoneOffset.UTC),null)).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
            assertThatThrownBy(()->arrangementRows.snapshot(point,null,null)).isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
        }finally{jdbc.update("UPDATE trade_arrangements SET spot_id=NULL WHERE reservation_id=?",reservation);}
    }
}
