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
}
