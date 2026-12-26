package com.neighbortrade.module.user.safety;

import com.neighbortrade.support.CompletedTradeFixture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class SafetyIntegrationTest extends CompletedTradeFixture {
    // This transactional fixture includes append-only records. Spring rolls back all rows.
    @Override protected void cleanup(){
        assertThat(org.springframework.test.context.transaction.TestTransaction.isActive()).isTrue();
        assertThat(org.springframework.test.context.transaction.TestTransaction.isFlaggedForRollback()).isTrue();
    }
    @Autowired ClosureService closures;

    @Test void revokeOnlyOwnedSession() throws Exception {
        String one=token(buyer), two=token(buyer), other=token(seller);
        mvc.perform(post("/api/safety/logout").header("Authorization",one)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization",one)).andExpect(status().isUnauthorized());
        for(String token:java.util.List.of(two,other))
            mvc.perform(get("/api/safety").header("Authorization",token)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_sessions WHERE user_id=? AND revoked_at IS NOT NULL",Integer.class,buyer)).isOne();
    }

    @Test void privacyVersionAndBlockers() throws Exception {
        String token=token(buyer);
        String body="{\"search\":false,\"ai\":false,\"version\":0}";
        mvc.perform(post("/api/safety/privacy").header("Authorization",token).contentType("application/json").content(body)).andExpect(status().isOk());
        mvc.perform(post("/api/safety/privacy").header("Authorization",token).contentType("application/json").content(body)).andExpect(status().isConflict());
        assertThat(closures.blockers(buyer)).isNotEmpty();
        closures.apply(buyer,"request");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_closures WHERE active_owner=?",Integer.class,buyer)).isOne();
        closures.apply(buyer,"withdraw");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_closures WHERE active_owner=?",Integer.class,buyer)).isZero();
    }

    @Test void resetDisabledAndIndependentReview() throws Exception {
        mvc.perform(post("/api/recovery/request").contentType("application/json").content("{}")).andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/safety/risks/check").header("Authorization",token(outsider))).andExpect(status().isOk());
        mvc.perform(get("/api/safety/risks?queue=true").header("Authorization",token(outsider))).andExpect(status().isForbidden());
        assertThat(RiskController.allowed("APPEALED","REVERSED",false,true,true)).isFalse();
        assertThat(RiskController.allowed("APPEALED","REVERSED",false,true,false)).isTrue();
        assertThat(RiskController.allowed("OPEN","WARNED",true,true,false)).isFalse();
    }
}
