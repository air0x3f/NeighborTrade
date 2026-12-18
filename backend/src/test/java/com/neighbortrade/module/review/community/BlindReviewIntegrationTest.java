package com.neighbortrade.module.review.community;

import com.neighbortrade.support.CompletedTradeFixture;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.review.dto.CreateReviewRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BlindReviewIntegrationTest extends CompletedTradeFixture {
    @Autowired PublicCredit credit;
    @Autowired ReviewRead read;
    @Autowired ReviewDiscussion messages;
    private CreateReviewRequest request(){
        return new CreateReviewRequest(2,"演示评价",4,3,2,5,null,List.of("CLEAN","SLOW"),true,true);
    }
    private long rate(){return reviews.create(actor(buyer),reservation,request()).id();}
    private ReviewRead.Trade row(long id){return read.trades(id,"ALL",reservation,0,10).content().get(0);}
    private void unlock(){reviews.create(actor(seller),reservation,5,"感谢");}
    @Test void noSideChannelAndAtomicReveal() throws Exception {
        complete();
        var before=credit.report(seller);
        long id=rate();
        assertThat(rate()).isEqualTo(id);
        assertThat(credit.report(seller)).isEqualTo(before);
        assertThat(row(buyer).sent().detail().accuracy()).isEqualTo(4);
        assertThat(row(seller).received()).isNull();
        assertThat(row(seller).canWrite()).isTrue();
        assertThat(reviews.forReservation(actor(seller),reservation)).isEmpty();
        assertThat(reviews.mine(actor(seller),"RECEIVED",0,10).totalElements()).isZero();
        assertThat(read.trades(buyer,"WAITING",null,0,10).totalElements()).isOne();
        assertThat(read.published(seller,"ALL",0,10).totalElements()).isZero();
        assertThatThrownBy(()->messages.post(actor(seller),id,true,"提前回复")).isInstanceOf(ApiException.class);
        unlock();
        assertThat(row(seller).received().canReply()).isTrue();
        assertThat(row(buyer).sent().canAdd()).isTrue();
        assertThat(read.published(buyer,"ALL",0,10).content()).isEmpty();
        var report=credit.report(seller);
        assertThat(report.ratings().sellerRate()).isZero();
        assertThat(report.top()).containsExactly(new PublicCredit.Tag("CLEAN",1));
        assertThat(report.ratings().communication()).isEqualByComparingTo("2");
        assertThat(report.ratings().fulfillment()).isNull();
        assertThat(report.badges()).containsExactly("初次成交");
        for(String filter:List.of("ALL","BAD","SELLER","TEXT")){
            var item=read.published(seller,filter,0,10).content().get(0);
            assertThat(item.authorId()).isNull();
            assertThat(item.detail().rating()).isEqualTo(2);
        }
        mvc.perform(get("/api/people/"+seller+"/reviews")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.content[0].reservationId").doesNotExist());
    }
    @Test void replyAddHideAndRetainScore(){
        complete();long id=rate();unlock();
        assertThatThrownBy(()->messages.post(actor(outsider),id,true,"越权")).isInstanceOf(ApiException.class);
        messages.post(actor(seller),id,true,"谢谢反馈");
        messages.post(actor(buyer),id,false,"体验补充");
        assertThatThrownBy(()->messages.post(actor(seller),id,true,"重复")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->messages.post(actor(buyer),id,false,"重复")).isInstanceOf(ApiException.class);
        var detail=read.published(seller,"ADDED",0,10).content().get(0).detail();
        assertThat(detail.reply().body()).isEqualTo("谢谢反馈");
        assertThat(detail.addendum().body()).isEqualTo("体验补充");
        assertThat(read.queue(0,10).totalElements()).isPositive();
        assertThatThrownBy(()->messages.hide(seller,id,"私自隐藏")).isInstanceOf(ApiException.class);
        messages.hide(outsider,id,"含有私人信息");
        assertThat(row(buyer).sent().hidden()).isTrue();
        assertThat(read.published(seller,"ALL",0,10).totalElements()).isZero();
        assertThat(credit.report(seller).summary().twoStarCount()).isOne();
        assertThat(credit.report(seller).top()).isEmpty();
    }
    @Test void singleSidedTimeoutWithoutSyntheticFiveStars(){
        complete();rate();
        assertThat(count("SELECT COUNT(*) FROM review_windows w JOIN reservations r ON r.id=w.reservation_id WHERE w.due_at=r.closed_at+INTERVAL 15 DAY AND r.id=?",reservation)).isOne();
        jdbc.update("UPDATE review_windows SET due_at=UTC_TIMESTAMP(3)-INTERVAL 1 SECOND WHERE reservation_id=?",reservation);
        jdbc.update("UPDATE scheduled_tasks SET scheduled_at=UTC_TIMESTAMP(3) WHERE task_type='REVIEW_UNLOCK' AND business_id=?",reservation);
        assertThatThrownBy(this::unlock).isInstanceOf(ApiException.class);
        runDue();
        assertThat(row(seller).unlockedAt()).isNotNull();
        assertThat(credit.report(buyer).summary().totalCount()).isZero();
        assertThat(credit.report(seller).summary().totalCount()).isOne();
        assertThatThrownBy(this::unlock).isInstanceOf(ApiException.class);
    }
    @Test void bothRaceAndAppendRaceWithRemoval()throws Exception{
        complete();race(this::rate,()->reviews.create(actor(seller),reservation,4,null));
        assertThat(reviews.forReservation(actor(seller),reservation)).hasSize(2);
        long id=rate();
        race(()->{messages.post(actor(buyer),id,false,"追加");return true;},()->{messages.hide(outsider,id,"涉及隐私");return true;});
        assertThat(read.published(seller,"ALL",0,10).totalElements()).isZero();
        assertThatThrownBy(()->messages.post(actor(buyer),id,false,"追加")).isInstanceOf(ApiException.class);
    }
    @ParameterizedTest @ValueSource(strings={"SWAP","INVALID","<script>",""})
    void validateDimensionsAndTags(String tag){
        complete();
        assertThatThrownBy(()->reviews.create(actor(seller),reservation,request())).isInstanceOf(ApiException.class);
        var invalid=new CreateReviewRequest(4,null,null,null,null,null,null,List.of(tag),false,false);
        assertThatThrownBy(()->reviews.create(actor(buyer),reservation,invalid)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->reviews.create(actor(buyer),reservation,
            new CreateReviewRequest(4,null,6,null,null,null,null,List.of(),false,false))).isInstanceOf(ApiException.class);
    }
    @Test void thresholds(){
        var trades=new PublicCredit.Trades(20,10,2,5,3);
        assertThat(PublicCredit.badges(trades,new PublicCredit.Ratings(null,null,null,null,null,20,95L,19,0))).hasSize(5);
        assertThat(PublicCredit.badges(trades,new PublicCredit.Ratings(null,null,null,null,null,9,100L,9,0))).doesNotContain("好评卖家");
    }

    @Test void oldOrderHasPrivateTextNoNewRatingOrWindow(){
        jdbc.update("UPDATE reservations SET status='COMPLETED',closed_at=UTC_TIMESTAMP(3) WHERE id=?",reservation);
        jdbc.update("UPDATE products SET listing_status='SOLD' WHERE id=?",product);
        reviews.create(actor(buyer),reservation,4,"历史正文");
        assertThat(row(seller).received().detail().content()).isEqualTo("历史正文");
        assertThat(row(seller).dueAt()).isNull();
        assertThat(credit.report(seller).summary().fourStarCount()).isOne();
        assertThat(credit.report(seller).ratings().accuracy()).isNull();
        assertThat(read.published(seller,"ALL",0,12).content()).isEmpty();
    }
    @Test void deadlineAndLateWriterRaceDoNotDoubleNotify()throws Exception{
        complete();rate();runDue();
        jdbc.update("UPDATE review_windows SET due_at=UTC_TIMESTAMP(3) WHERE reservation_id=?",reservation);
        jdbc.update("UPDATE scheduled_tasks SET scheduled_at=UTC_TIMESTAMP(3) WHERE task_type='REVIEW_UNLOCK' AND business_id=?",reservation);
        var raceResult=race(()->{unlock();return true;},executor::runOne);runDue();
        assertThat(raceResult).anyMatch(ApiException.class::isInstance);
        assertThat(count("SELECT COUNT(*) FROM reviews WHERE reservation_id=?",reservation)).isOne();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_id=? AND notification_type='REVIEW_UNLOCKED'",reservation)).isOne();
        assertThat(row(seller).canWrite()).isFalse();
    }
    @Test void expiredAddendumAndChangedConsentRejected(){
        complete();long id=rate();unlock();
        assertThatThrownBy(()->reviews.create(actor(buyer),reservation,2,"演示评价")).isInstanceOf(ApiException.class);
        jdbc.update("UPDATE review_windows SET unlocked_at=UTC_TIMESTAMP(3)-INTERVAL 31 DAY WHERE reservation_id=?",reservation);
        assertThat(row(buyer).sent().canAdd()).isFalse();
        assertThatThrownBy(()->messages.post(actor(buyer),id,false,"补充")).isInstanceOf(ApiException.class);
    }
}
