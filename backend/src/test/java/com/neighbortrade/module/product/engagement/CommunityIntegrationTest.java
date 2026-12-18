package com.neighbortrade.module.product.engagement;

import com.neighbortrade.support.CompletedTradeFixture;
import com.neighbortrade.common.exception.ApiException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CommunityIntegrationTest extends CompletedTradeFixture {
    @org.springframework.test.context.DynamicPropertySource
    static void storage(org.springframework.test.context.DynamicPropertyRegistry registry){
        var root=java.nio.file.Path.of("target","avatar-tests",UUID.randomUUID().toString()).toAbsolutePath();
        registry.add("neighbortrade.storage.image-root",root::toString);
    }
    @Autowired CommunityService service;
    @Autowired AvatarService avatars;
    @Autowired SocialNotices social;
    @Autowired TransactionTemplate tx;
    @AfterEach void cleanupCommunity(){
        avatars.remove(buyer); avatars.clean();
        for(long uid:List.of(buyer,seller,outsider)){
            cleanNotices("USER",uid);
            jdbc.update("DELETE FROM avatar_versions WHERE user_id=?",uid);
            jdbc.update("DELETE FROM user_follows WHERE follower_id=?",uid);
            jdbc.update("DELETE FROM community_profiles WHERE user_id=?",uid);
        }
        cleanNotices("USER",product);
        jdbc.update("DELETE FROM scheduled_tasks WHERE business_type='USER' AND business_id=?",product);
        jdbc.update("DELETE FROM community_publications WHERE product_id=?",product);
    }
    @Test void publicFieldsOptInAndPrivateLists()throws Exception{
        var before=service.mine(seller);
        assertThat(before.settings().anonymousReviews()).isTrue();
        assertThat(service.profile(buyer,seller).bio()).isNull();
        assertThatThrownBy(()->service.members(buyer,seller,false,"",false,false,0,10)).isInstanceOf(ApiException.class);
        var value=new Community.Settings("甲","介绍","签名","河北","石家庄","自提",List.of(),"ALL",
            true,true,false,true,true,true,false,true,true,true,false,false);
        assertThat(service.save(seller,value).settings()).isEqualTo(value);
        var profile=service.profile(buyer,seller);
        assertThat(profile.bio()).isEqualTo("介绍");
        assertThat(profile.user().signature()).isNull();
        assertThat(profile.city()).isEqualTo("石家庄");
        mvc.perform(get("/api/people/"+seller)).andExpect(status().isOk()).andExpect(jsonPath("$.data.area").doesNotExist());
        mvc.perform(get("/api/people/"+seller+"/products")).andExpect(status().isOk());
        mvc.perform(get("/api/my/community")).andExpect(status().isUnauthorized());
        assertThatThrownBy(()->Community.safe("联系 13812345678")).isInstanceOf(ApiException.class);
    }
    @Test void concurrentFollowAndCooldown()throws Exception{
        assertThatThrownBy(()->service.follow(buyer,buyer,true)).isInstanceOf(ApiException.class);
        race(()->service.follow(buyer,seller,true),()->service.follow(buyer,seller,true));
        assertThat(service.mine(seller).fanCount()).isOne();
        assertThat(service.follow(seller,buyer,true).fan()).isTrue();
        assertThat(service.members(buyer,buyer,true,"",true,true,0,10).totalElements()).isOne();
        service.remove(buyer,List.of(seller));
        assertThat(service.mine(buyer).followingCount()).isZero();
        service.follow(buyer,seller,true);
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE notification_type='NEW_FOLLOWER' AND recipient_id=?",seller)).isOne();
        assertThat(service.follow(buyer,seller,false).following()).isFalse();
        runDue();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE notification_type='NEW_FOLLOWER' AND delivery_status='SENT' AND recipient_id=?",seller)).isZero();
    }
    @Test void publicationIsUniqueAndFeedTracksVisibility(){
        service.follow(buyer,seller,true);service.alerts(buyer,seller,true);
        tx.executeWithoutResult(s->{social.listed(product);social.listed(product);});
        runDue();
        assertThat(service.feed(buyer,seller,"ALL",0,10).totalElements()).isOne();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE notification_type='FOLLOWED_PRODUCT' AND delivery_status='SENT' AND business_id=?",product)).isOne();
        service.follow(buyer,seller,false);
        assertThat(service.feed(buyer,null,"ALL",0,10).content()).isEmpty();
    }
    MockMultipartFile png()throws Exception{
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(120,100,1),"png",bytes);
        return new MockMultipartFile("file","photo.png","image/png",bytes.toByteArray());
    }
    @Test void pendingPrivateStaleRejectedOldRetainedAndRevoked()throws Exception{
        long id=avatars.upload(buyer,png()).id();
        assertThatThrownBy(()->avatars.bytes(buyer,id,false,true)).isInstanceOf(ApiException.class);
        assertThat(avatars.bytes(buyer,id,true,false)).isNotEmpty();
        mvc.perform(get("/api/avatars/"+buyer+"/pending/"+id).header("Authorization",token(seller))).andExpect(status().isForbidden());
        avatars.audit(outsider,id,true,null);
        assertThat(service.mine(buyer).avatarId()).isEqualTo(id);
        long old=avatars.upload(buyer,png()).id(),latest=avatars.upload(buyer,png()).id();
        assertThatThrownBy(()->avatars.audit(outsider,old,true,null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->avatars.audit(outsider,latest,false," ")).isInstanceOf(ApiException.class);
        avatars.audit(outsider,latest,false,"图片不清晰");
        assertThat(avatars.bytes(buyer,id,false,true)).isNotEmpty();
        assertThat(avatars.list(buyer,0,5).content().get(0).reason()).isEqualTo("图片不清晰");
        avatars.remove(buyer);
        assertThatThrownBy(()->avatars.bytes(buyer,id,false,false)).isInstanceOf(ApiException.class);
        assertThat(service.mine(buyer).avatarId()).isNull();
    }
    @Test void rejectImpostors()throws Exception{
        var bytes=png().getBytes();
        for(var file:List.of(new MockMultipartFile("file","a.jpg","image/jpeg",bytes),
            new MockMultipartFile("file","a.png","image/png",new byte[]{1,2}),new MockMultipartFile("file",new byte[0])))
            assertThatThrownBy(()->avatars.upload(buyer,file)).isInstanceOf(ApiException.class);
    }

    @Test void concurrentUploadsOnlyOneCanBeApproved()throws Exception{
        var result=race(()->avatars.upload(buyer,png()),()->avatars.upload(buyer,png()));
        assertThat(result).allMatch(AvatarService.Version.class::isInstance);
        var versions=avatars.list(buyer,0,10).content();
        assertThat(versions).extracting(AvatarService.Version::state).containsExactly("PENDING","REPLACED");
        long id=versions.get(0).id();
        var decisions=race(()->{avatars.audit(seller,id,true,null);return true;},
                           ()->{avatars.audit(outsider,id,false,"拒绝");return true;});
        assertThat(decisions.stream().filter(ApiException.class::isInstance)).hasSize(1);
        avatars.remove(buyer);avatars.clean();
        assertThat(count("SELECT COUNT(*) FROM avatar_versions WHERE cleaned_at IS NOT NULL AND user_id=?",buyer)).isEqualTo(2);
    }
    @Test void oversizedAndExcessiveDimensionsCannotCreatePendingVersions()throws Exception{
        var out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4097,10,1),"png",out);
        for(byte[] bytes:List.of(out.toByteArray(),new byte[4194305]))
            assertThatThrownBy(()->avatars.upload(buyer,new MockMultipartFile("file","x.png","image/png",bytes))).isInstanceOf(ApiException.class);
        assertThat(avatars.list(buyer,0,10).totalElements()).isZero();
    }
    @Test void suspendedMemberGoneAndLimitedEndpointsGuarded()throws Exception{
        service.follow(buyer,seller,true);
        jdbc.update("UPDATE users SET status='SUSPENDED' WHERE id=?",seller);
        assertThat(service.mine(buyer).followingCount()).isZero();
        assertThatThrownBy(()->service.profile(buyer,seller)).isInstanceOf(ApiException.class);
        mvc.perform(get("/api/moderation/avatars").header("Authorization",token(buyer))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reviews").header("Authorization",token(buyer))).andExpect(status().isForbidden());
        mvc.perform(get("/api/people/"+seller)).andExpect(status().isNotFound());
    }
    @Test void unsubscribeBeforeDeliverySuppressesOldNotice(){
        service.follow(buyer,seller,true);service.alerts(buyer,seller,true);runDue();
        tx.executeWithoutResult(s->social.listed(product));
        assertThat(executor.runOne()).isTrue();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE notification_type='FOLLOWED_PRODUCT' AND delivery_status='PENDING' AND business_id=?",product)).isOne();
        service.follow(buyer,seller,false);runDue();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE notification_type='FOLLOWED_PRODUCT' AND delivery_status='FAILED' AND business_id=?",product)).isOne();
    }
    @Test void disabledAlertsDoNotPreventFeed(){
        service.follow(buyer,seller,true);
        tx.executeWithoutResult(s->social.listed(product));runDue();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE notification_type='FOLLOWED_PRODUCT' AND business_id=?",product)).isZero();
        assertThat(service.feed(buyer,seller,"SALE",0,10).totalElements()).isOne();
        assertThat(service.feed(buyer,seller,"GIFT",0,10).totalElements()).isZero();
    }

    @Test void legacyNameCannotBypassPublicTextRules()throws Exception{
        mvc.perform(put("/api/auth/profile").header("Authorization",token(buyer)).contentType("application/json")
            .content("{\"displayName\":\"联系 13812345678\"}")).andExpect(status().isBadRequest());
        assertThat(service.profile(seller,buyer).user().displayName()).isEqualTo("Completion tester");
    }
    @Test void storefrontPagesBeyondSixAndLegacyRailStaysShort()throws Exception{
        var added=new ArrayList<Long>();
        try{
            for(int i=0;i<9;i++){
                long pid=ids.nextId();added.add(pid);
                jdbc.update("""
                    INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,
                        province_code,city_code,district_code,location_text,audit_status,listing_status,published_at)
                    VALUES (?,?,?,?,'test description',20,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED',UTC_TIMESTAMP(3))
                    """,pid,seller,category,"Extra fixture "+i);
            }
            mvc.perform(get("/api/people/"+seller+"/products?size=8&page=0&availability=FREE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content.length()").value(8));
            mvc.perform(get("/api/people/"+seller+"/products?size=8&page=1&availability=FREE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content.length()").value(1));
            mvc.perform(get("/api/products?sellerId="+seller+"&size=8"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content.length()").value(6));
        }finally{
            for(long pid:added)jdbc.update("DELETE FROM products WHERE id=? AND seller_id=?",pid,seller);
        }
    }
}
