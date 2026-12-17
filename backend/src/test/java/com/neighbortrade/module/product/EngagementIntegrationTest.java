package com.neighbortrade.module.product;

import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository;
import com.neighbortrade.module.notification.service.*;
import com.neighbortrade.module.product.engagement.*;
import com.neighbortrade.module.product.entity.*;
import com.neighbortrade.module.user.entity.UserStatus;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class EngagementIntegrationTest {
    @Autowired EngagementService service;
    @Autowired DiscoveryService discovery;
    @Autowired SellerAnalyticsService analytics;
    @Autowired ProductPriceAlerts prices;
    @Autowired NotificationService notifications;
    @Autowired ScheduledTaskFailureService failure;
    @Autowired ScheduledTaskRepository tasks;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired SnowflakeIdGenerator ids;
    ProductTestFixture fixture;
    long seller,buyer,other,cat,id;
    String word;

    @BeforeEach void setup() {
        fixture=new ProductTestFixture(db,ids);
        seller=fixture.createUser(UserStatus.ACTIVE);
        buyer=fixture.createUser(UserStatus.ACTIVE);
        other=fixture.createUser(UserStatus.ACTIVE);
        word="Lamp"+ids.nextId();
        cat=fixture.createCategory(null,word,1,true);
        id=listed(seller);
    }

    long listed(long owner) {
        return fixture.createProduct(owner,cat,word,AuditStatus.APPROVED,ListingStatus.LISTED);
    }

    @Test void favoritesAreIdempotentPrivateAndNotSales() {
        assertThat(service.favorite(buyer,id).favorites()).isOne();
        assertThat(service.favorite(buyer,id).favorites()).isOne();
        assertThat(service.counters(other,List.of(id)).get(0).favorite()).isFalse();
        assertThat(service.feed(other,true,0,10,null,null,null).totalElements()).isZero();
        service.remove(other,true,List.of(id));
        assertThat(service.feed(buyer,true,0,10,"SALE","FREE",word).content()).hasSize(1);
        assertThatThrownBy(()->service.remove(buyer,true,List.of(id,-1L))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->service.remove(buyer,true,Collections.nCopies(51,id))).isInstanceOf(ApiException.class);
        service.remove(buyer,true,List.of(id,id));
        service.remove(buyer,true,List.of(id));
        var data=analytics.summary(seller,id);
        assertThat(data.favorites()).isZero();
        assertThat(data.trend().get(6).additions()).isOne();
        assertThat(data.sales().getReservations()).isZero();
    }

    @Test void privateChangesCannotBeReadOrProbed() {
        assertThatThrownBy(()->service.favorite(seller,id)).isInstanceOf(ApiException.class);
        service.favorite(buyer,id);
        db.update("UPDATE products SET listing_status='DELISTED', title='secret edit' WHERE id=?",id);
        var hidden=service.feed(buyer,true,0,12,null,"DELISTED",null).content().get(0);
        assertThat(hidden.title()).isNull();
        assertThat(hidden.price()).isNull();
        assertThat(service.feed(buyer,true,0,12,null,null,"secret").totalElements()).isZero();
        assertThatThrownBy(()->service.favorite(other,id)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->service.view(other,id,null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->analytics.summary(buyer,id)).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->analytics.items(buyer,List.of(id))).isInstanceOf(ApiException.class);
    }

    @Test void visitsAreIndependentOfFootprints() {
        UUID guest=UUID.randomUUID();
        assertThat(service.view(seller,id,null).views()).isZero();
        service.view(0,id,guest);
        assertThat(service.view(0,id,guest).views()).isOne();
        service.view(buyer,id,null);
        service.view(buyer,id,null);
        service.remove(other,false,List.of(id));
        assertThat(service.feed(other,false,0,12,null,null,null).content()).isEmpty();
        assertThat(service.feed(buyer,false,0,12,null,null,null).content()).hasSize(1);
        service.remove(buyer,false,List.of(id));
        assertThat(service.feed(buyer,false,0,12,null,null,null).content()).isEmpty();
        service.view(buyer,id,null);
        service.clear(buyer);
        service.privacy(buyer,false);
        db.update("UPDATE product_view_guards SET counted_at=UTC_TIMESTAMP()-INTERVAL 31 MINUTE WHERE product_id=?",id);
        assertThat(service.view(buyer,id,null).views()).isEqualTo(3);
        assertThat(service.feed(buyer,false,0,12,null,null,null).totalElements()).isZero();
        assertThat(analytics.items(seller,List.of(id)).get(0).lastWeek()).isEqualTo(3);
    }

    @Test void searchesHaveBoundedPrivateHistoryAndPublicThreshold() {
        for(int i=0;i<23;i++) discovery.save(buyer," item "+i+" ");
        discovery.save(buyer,"item 22");
        assertThat(discovery.history(buyer)).hasSize(20).doesNotContain("item 0");
        assertThat(discovery.history(other)).isEmpty();
        discovery.forget(buyer,"item 22");
        assertThat(discovery.history(buyer)).hasSize(19);
        discovery.forget(buyer,null);
        assertThat(discovery.history(buyer)).isEmpty();
        for(long uid:List.of(seller,buyer,other)) {
            discovery.save(uid,"13812345678");
            discovery.save(uid,"图书");
            discovery.save(uid,"图书");
        }
        assertThat(discovery.hot()).contains("图书").doesNotContain("13812345678");
        db.update("UPDATE search_samples SET searched_at=UTC_TIMESTAMP()-INTERVAL 8 DAY WHERE keyword='图书'");
        assertThat(discovery.hot()).doesNotContain("图书");
        assertThatThrownBy(()->discovery.save(buyer,"  ")).isInstanceOf(ApiException.class);
    }

    @Test void recommendationsExcludeSameSellerPrivateAndOccupied() {
        listed(seller);
        long match=listed(other);
        long busy=listed(other);
        fixture.createReservation(busy,buyer,other,ReservationStatus.PENDING);
        fixture.createProduct(other,cat,word+"Hidden",AuditStatus.PENDING,ListingStatus.DRAFT);
        long weaker=listed(other);
        db.update("UPDATE products SET price=800,title='Another' WHERE id=?",weaker);
        assertThat(discovery.suggest(word)).containsExactly(word);
        assertThat(discovery.similar(id)).extracting(Engagement.Suggestion::productId).containsExactly(match,weaker);
    }

    @Test void footprintRetentionDropsOnlyOldestAndDeletionIsPrivate() {
        for (int i=0; i<500; i++) {
            long product=listed(seller);
            db.update("INSERT INTO product_footprints VALUES (?,?,UTC_TIMESTAMP(3)-INTERVAL ? MINUTE)",
                    buyer, product, i+1);
        }
        service.view(buyer,id,null);
        service.remove(other,false,List.of(id));
        var page=service.feed(buyer,false,0,12,null,null,null);
        assertThat(page.totalElements()).isEqualTo(500);
        assertThat(page.content().get(0).productId()).isEqualTo(id);
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM product_footprints WHERE user_id=?
                AND viewed_at<=UTC_TIMESTAMP(3)-INTERVAL 500 MINUTE
                """,Integer.class,buyer)).isZero();
        db.update("UPDATE products SET listing_status='SOLD' WHERE id=?",id);
        var sold=service.feed(buyer,false,0,12,null,null,null).content().get(0);
        assertThat(sold.status()).isEqualTo("SOLD");
        assertThat(sold.coverImageUrl()).isNull();
        assertThat(sold.title()).isNull();
    }

    @Test void publicFiltersCombineAndRejectInvalidInput() throws Exception {
        db.update("UPDATE products SET price=0,intent_type='GIFT' WHERE id=?",id);
        String filter="/api/products?categoryId="+cat+"&conditionCode=GOOD&provinceCode=310000&intentType=GIFT&minPrice=0&maxPrice=0.00";
        mvc.perform(get(filter+"&publishedDays=1")).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        db.update("UPDATE products SET published_at=UTC_TIMESTAMP()-INTERVAL 25 HOUR WHERE id=?",id);
        mvc.perform(get(filter+"&publishedDays=1")).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(get(filter+"&publishedDays=3")).andExpect(jsonPath("$.data.totalElements").value(1));
        for(String param:List.of("minPrice=-1","minPrice=2&maxPrice=1","maxPrice=2.001","publishedDays=2","minPrice=100000000"))
            mvc.perform(get("/api/products?"+param)).andExpect(status().isBadRequest());
        for(String path:List.of("favorites","analytics","searches","footprints"))
            mvc.perform(get("/api/my/"+path)).andExpect(status().isUnauthorized());
    }

    @Test void sellerCountsEachBusinessTransactionOnce() {
        long a=fixture.createReservation(id,buyer,seller,ReservationStatus.COMPLETED);
        long b=fixture.createReservation(listed(seller),buyer,seller,ReservationStatus.COMPLETED);
        db.update("INSERT INTO reservation_bundles(id,buyer_id,idempotency_key) VALUES (?,?,?)",a,buyer,UUID.randomUUID().toString());
        db.update("INSERT INTO reservation_bundle_items(reservation_id,bundle_id) VALUES (?,?),(?,?)",a,a,b,a);
        long x=listed(seller),y=listed(buyer);
        long r=fixture.createReservation(x,buyer,seller,ReservationStatus.COMPLETED);
        long s=fixture.createReservation(y,seller,buyer,ReservationStatus.COMPLETED);
        db.update("""
                INSERT INTO exchange_proposals(id,proposer_id,counterparty_id,offered_product_id,target_product_id,status,
                  offer_message,expires_at,expected_offered_updated_at,expected_target_updated_at,
                  first_reservation_id,second_reservation_id,idempotency_key)
                VALUES (?,?,?,?,?,'COMPLETED','fixture',NOW(),NOW(),NOW(),?,?,?)
                """,ids.nextId(),buyer,seller,y,x,r,s,UUID.randomUUID().toString());
        fixture.createReservation(listed(seller),buyer,seller,ReservationStatus.CANCELLED);
        long w=listed(seller);
        long claimed=fixture.createReservation(w,buyer,seller,ReservationStatus.PENDING);
        db.update("INSERT INTO reservation_waitlist(id,product_id,buyer_id,status,reservation_id) VALUES (?,?,?,'CLAIMED',?)",
                ids.nextId(),w,buyer,claimed);
        assertThat(analytics.summary(seller,null).sales()).isEqualTo(new Engagement.Sales(1,1,1,1,2));
    }

    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentWritesKeepOneFavoriteAndOneView() throws Exception {
        var pool=Executors.newFixedThreadPool(4);
        var gate=new CyclicBarrier(4);
        try {
            var futures=new ArrayList<Future<?>>();
            for(int i=0;i<4;i++) futures.add(pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                service.favorite(buyer,id);
                return service.view(buyer,id,null);
            }));
            for(var future:futures) future.get(25,TimeUnit.SECONDS);
            var data=analytics.summary(seller,id);
            assertThat(data.views()).isOne();
            assertThat(data.favorites()).isOne();
            assertThat(data.trend().get(6).additions()).isOne();
        } finally {pool.shutdownNow();}
    }

    void publish(int amount) {
        tx.executeWithoutResult(status->{
            db.update("UPDATE products SET price=?,audit_status='APPROVED',listing_status='LISTED',published_at=UTC_TIMESTAMP(3) WHERE id=?",amount,id);
            prices.listed(id);
        });
    }

    ScheduledTaskRepository.ClaimedTask claim(long businessId,String type) {
        long task=db.queryForObject("SELECT id FROM scheduled_tasks WHERE business_id=? AND task_type=? AND status='PENDING'",Long.class,businessId,type);
        String token=UUID.randomUUID().toString();
        db.update("UPDATE scheduled_tasks SET status='RUNNING',attempt_count=attempt_count+1,lease_owner=?,lease_expires_at=UTC_TIMESTAMP()+INTERVAL 60 SECOND WHERE id=?",token,task);
        return new ScheduledTaskRepository.ClaimedTask(task,type,type.equals("SEND_NOTIFICATION")?"NOTIFICATION":"PRODUCT",businessId,1,5,token);
    }

    @Test @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void lowerPriceIsGatedRetriedAndDeliveredOnce() {
        publish(100);
        service.favorite(buyer,id);
        service.alert(buyer,id,true);
        service.favorite(other,id);
        service.alert(other,id,true);
        publish(110);
        publish(110);
        db.update("UPDATE products SET price=70,listing_status='DELISTED',audit_status='PENDING' WHERE id=?",id);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM scheduled_tasks WHERE business_id=?",Integer.class,id)).isZero();
        publish(70);
        var job=claim(id,"PRODUCT_PRICE_DROP");
        prices.execute(job);
        prices.execute(job);
        tasks.markSuccess(job.id(),job.leaseToken());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notifications WHERE business_id=?",Integer.class,id)).isEqualTo(2);
        service.alert(other,id,false);
        for (long uid:List.of(buyer,other)) {
            long notice=db.queryForObject("SELECT id FROM notifications WHERE business_id=? AND recipient_id=?",Long.class,id,uid);
            var delivery=claim(notice,"SEND_NOTIFICATION");
            failure.fail(delivery,new IllegalStateException("temporary"));
            assertThat(tasks.findById(delivery.id()).orElseThrow().status()).isEqualTo("PENDING");
            notifications.send(claim(notice,"SEND_NOTIFICATION"));
            assertThat(db.queryForObject("SELECT delivery_status FROM notifications WHERE id=?",String.class,notice))
                    .isEqualTo(uid==buyer?"SENT":"FAILED");
        }
        assertThat(notifications.unreadCount(buyer)).isOne();
        assertThat(notifications.unreadCount(other)).isZero();
        publish(60);
        var again=claim(id,"PRODUCT_PRICE_DROP");
        prices.execute(again);
        tasks.markSuccess(again.id(),again.leaseToken());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notifications WHERE business_id=?",Integer.class,id)).isEqualTo(2);
        db.update("UPDATE products SET intent_type='GIFT',price=0 WHERE id=?",id);
        publish(0);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM scheduled_tasks WHERE business_id=? AND status='PENDING'",
                Integer.class,id)).isZero();
    }
}
