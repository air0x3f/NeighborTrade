package com.neighbortrade.integration;

import com.neighbortrade.support.CompletedTradeFixture;
import com.neighbortrade.module.admin.service.CancellationReviewService;
import com.neighbortrade.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PlatformGovernanceIntegrationTest extends CompletedTradeFixture {
    @Autowired CancellationReviewService queue;
    private void admin() { jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,3)",outsider); }
    private long escalate() {
        var request=cancellations.create(actor(buyer),reservation,"review queue reason");runDue();
        var start=LocalDateTime.now(java.time.Clock.systemUTC()).minusHours(49);
        jdbc.update("UPDATE notifications SET sent_at=? WHERE id=(SELECT notice_notification_id FROM cancellation_requests WHERE id=?)",start,request.id());
        jdbc.update("UPDATE case_deadlines SET started_at=?,deadline_at=? WHERE case_type='CANCELLATION_REQUEST' AND case_id=?",start,start.plusHours(48),request.id());
        // Resolve detects the real elapsed deadline, commits escalation, and returns a conflict.
        assertThatThrownBy(()->cancellations.resolve(actor(seller),request.id(),"APPROVED",null)).isInstanceOf(ApiException.class);
        assertThat(reservationStatus()).isEqualTo("PLATFORM_REVIEW");
        return request.id();
    }
    @Test void onlyAdministratorsCanAccessTheQueue() throws Exception {
        mvc.perform(get("/api/admin/cancellation-reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/cancellation-reviews").header("Authorization",token(buyer))).andExpect(status().isForbidden());
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,2)",outsider);
        mvc.perform(get("/api/admin/cancellation-reviews").header("Authorization",token(outsider))).andExpect(status().isForbidden());
        assertThatThrownBy(()->queue.page(actor(buyer),0,20)).isInstanceOf(ApiException.class);
    }
    @Test void actualEscalationAppearsWithDeliveryFactsAndRemainsReadOnly() throws Exception {
        admin();long request=escalate();
        int auditBefore=count("SELECT COUNT(*) FROM audit_logs WHERE business_type='CANCELLATION_REQUEST' AND business_id=?",request);
        mvc.perform(get("/api/admin/cancellation-reviews").header("Authorization",token(outsider)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(request));
        mvc.perform(get("/api/admin/cancellation-reviews/"+request).header("Authorization",token(outsider)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.request.requestReason").value("review queue reason"))
                .andExpect(jsonPath("$.data.notices[0].deliveryStatus").value("SENT"))
                .andExpect(jsonPath("$.data.notices[0].latestAttemptNo").value(1))
                .andExpect(jsonPath("$.data.tasks[0].notificationId").isNumber())
                .andExpect(jsonPath("$.data.request.shippingAddress").doesNotExist());
        assertThat(reservationStatus()).isEqualTo("PLATFORM_REVIEW");assertOccupied();
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_type='CANCELLATION_REQUEST' AND business_id=?",request)).isEqualTo(auditBefore);
    }
    @Test void ordinaryPendingAndHistoricalResolvedRequestsAreNotInTheQueue() throws Exception {
        admin();var request=cancellations.create(actor(buyer),reservation,"ordinary pending");
        mvc.perform(get("/api/admin/cancellation-reviews").header("Authorization",token(outsider))).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(get("/api/admin/cancellation-reviews/"+request.id()).header("Authorization",token(outsider))).andExpect(status().isNotFound());
        cancellations.resolve(actor(buyer),request.id(),"WITHDRAWN",null);
        mvc.perform(get("/api/admin/cancellation-reviews").header("Authorization",token(outsider))).andExpect(jsonPath("$.data.totalElements").value(0));
    }
    @Test void malformedPagingAndMissingDetailsAreRejected() throws Exception {
        admin();
        for(String query:new String[]{"?page=-1","?size=0","?size=51"})
            mvc.perform(get("/api/admin/cancellation-reviews"+query).header("Authorization",token(outsider))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/cancellation-reviews/"+ids.nextId()).header("Authorization",token(outsider))).andExpect(status().isNotFound());
    }
}
