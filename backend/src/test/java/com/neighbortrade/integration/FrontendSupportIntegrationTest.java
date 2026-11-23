package com.neighbortrade.integration;

import com.neighbortrade.support.CompletedTradeFixture;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FrontendSupportIntegrationTest extends CompletedTradeFixture {
    @Test void systemNotificationRetainsNullBusinessIdentifier() throws Exception {
        long notice=ids.nextId();
        try {
            jdbc.update("INSERT INTO notifications(id,recipient_id,business_type,business_id,notification_type,title,content,delivery_status,sent_at) VALUES (?,?,'SYSTEM',NULL,'SYSTEM_NOTICE','System notice','System content','SENT',UTC_TIMESTAMP(3))",notice,seller);
            mvc.perform(get("/api/my/notifications?status=SENT").header("Authorization",token(seller)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].businessId").isEmpty());
            mvc.perform(post("/api/my/notifications/"+notice+"/read").header("Authorization",token(seller))).andExpect(status().isOk());
        } finally { jdbc.update("DELETE FROM notifications WHERE id=?",notice); }
    }
    @Test void ownerCollectionIsScopedAndReportsOccupancy() throws Exception {
        mvc.perform(get("/api/my/products").header("Authorization",token(seller)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
            .andExpect(jsonPath("$.data.content[0].id").value(product))
            .andExpect(jsonPath("$.data.content[0].availability").value("RESERVED"));
        mvc.perform(get("/api/my/products").header("Authorization",token(buyer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(0));
    }
    @Test void ownerCollectionRequiresLoginAndValidBounds() throws Exception {
        mvc.perform(get("/api/my/products")).andExpect(status().isUnauthorized());
        for(String q:new String[]{"?page=-1","?size=0","?size=51"})
            mvc.perform(get("/api/my/products"+q).header("Authorization",token(seller))).andExpect(status().isBadRequest());
    }
    @Test void readReceiptIsRecipientOnlyAndIdempotentWithoutChangingDeliveryOrDeadline() throws Exception {
        var request=cancellations.create(actor(buyer),reservation,"frontend test");runDue();
        long notice=jdbc.queryForObject("SELECT id FROM notifications WHERE business_type='CANCELLATION_REQUEST' AND business_id=? AND notification_type='CANCELLATION_REQUESTED'",Long.class,request.id());
        var sent=jdbc.queryForMap("SELECT delivery_status,sent_at FROM notifications WHERE id=?",notice);
        var deadline=jdbc.queryForMap("SELECT deadline_at FROM case_deadlines WHERE case_type='CANCELLATION_REQUEST' AND case_id=?",request.id());
        int attempts=count("SELECT COUNT(*) FROM notification_delivery_attempts WHERE notification_id=?",notice);
        mvc.perform(post("/api/my/notifications/"+notice+"/read").header("Authorization",token(outsider))).andExpect(status().isNotFound());
        mvc.perform(get("/api/my/notifications/unread-count").header("Authorization",token(seller))).andExpect(status().isOk()).andExpect(jsonPath("$.data").value(1));
        mvc.perform(post("/api/my/notifications/"+notice+"/read").header("Authorization",token(seller))).andExpect(status().isOk());
        var read=jdbc.queryForObject("SELECT read_at FROM notifications WHERE id=?",java.time.LocalDateTime.class,notice);
        mvc.perform(post("/api/my/notifications/"+notice+"/read").header("Authorization",token(seller))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT read_at FROM notifications WHERE id=?",java.time.LocalDateTime.class,notice)).isEqualTo(read);
        assertThat(jdbc.queryForMap("SELECT delivery_status,sent_at FROM notifications WHERE id=?",notice)).isEqualTo(sent);
        assertThat(jdbc.queryForMap("SELECT deadline_at FROM case_deadlines WHERE case_type='CANCELLATION_REQUEST' AND case_id=?",request.id())).isEqualTo(deadline);
        assertThat(count("SELECT COUNT(*) FROM notification_delivery_attempts WHERE notification_id=?",notice)).isEqualTo(attempts);
        mvc.perform(get("/api/my/notifications/unread-count").header("Authorization",token(seller))).andExpect(jsonPath("$.data").value(0));
    }
    @Test void undeliveredNotificationsCannotBeRead() throws Exception {
        var request=cancellations.create(actor(buyer),reservation,"frontend test");
        long notice=jdbc.queryForObject("SELECT id FROM notifications WHERE business_type='CANCELLATION_REQUEST' AND business_id=? AND notification_type='CANCELLATION_REQUESTED'",Long.class,request.id());
        mvc.perform(post("/api/my/notifications/"+notice+"/read").header("Authorization",token(seller))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT read_at FROM notifications WHERE id=?",java.time.LocalDateTime.class,notice)).isNull();
        mvc.perform(get("/api/my/notifications/unread-count").header("Authorization",token(seller))).andExpect(jsonPath("$.data").value(0));
    }
    @Test void completionAndCancellationAreValidCollectionFilters() throws Exception {
        jdbc.update("DELETE FROM reservations WHERE id=?",reservation);
        reservation=reservationService.create(actor(buyer),product,"frontend filter test").summary().id();
        reservationService.accept(actor(seller),reservation,null);
        var request=cancellations.create(actor(buyer),reservation,"check active filter");
        mvc.perform(get("/api/my/reservations?status=CANCEL_PENDING").header("Authorization",token(buyer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        cancellations.resolve(actor(buyer),request.id(),"WITHDRAWN",null);
        complete();
        mvc.perform(get("/api/my/reservations?status=COMPLETED").header("Authorization",token(buyer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        for(String filter:new String[]{"COMPLETED","CANCEL_PENDING","PLATFORM_REVIEW","FORCE_TERMINATED"})
            mvc.perform(get("/api/my/reservations?status="+filter).header("Authorization",token(buyer))).andExpect(status().isOk());
        mvc.perform(get("/api/my/reservations?status=UNKNOWN").header("Authorization",token(buyer))).andExpect(status().isBadRequest());
    }
}
