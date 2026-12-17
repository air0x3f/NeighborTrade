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
}
