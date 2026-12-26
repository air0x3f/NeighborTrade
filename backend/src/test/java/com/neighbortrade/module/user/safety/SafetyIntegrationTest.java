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
    @Autowired com.neighbortrade.module.user.service.AccountAccessService access;
    @Test void closingUserRetainsOnlyFulfillmentCapability() {
        closures.apply(buyer,"request");
        var actor=access.loadActiveUser(buyer).orElseThrow();
        assertThat(access.access(buyer).canTrade()).isFalse();
        assertThat(access.requireCapability(actor,"FULFILLMENT")).isTrue();
        org.assertj.core.api.Assertions.assertThatThrownBy(()->access.requireCapability(actor,"TRADING"))
                .isInstanceOf(com.neighbortrade.common.exception.ApiException.class);
        assertThat(reservationStatus()).isEqualTo("ACCEPTED");
        assertThat(closures.blockers(buyer)).contains("预约与交接");
    }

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

    @Autowired AccountSecurity accounts;
    @Test void passwordAndResetInvalidateTickets() throws Exception {
        String current=token(buyer), remote=token(buyer);
        jdbc.update("UPDATE users SET password_hash=? WHERE id=?",accounts.passwords.encode("sample-pass-1"),buyer);
        String body="{\"password\":\"sample-pass-1\",\"next\":\"sample-pass-2\"}";
        for(String path:java.util.List.of("export","closure/request","closure/withdraw","password")){
            mvc.perform(post("/api/safety/"+path).header("Authorization",current).contentType("application/json").content(body))
                    .andExpect(status().isOk());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_sessions WHERE user_id=? AND revoked_at IS NULL",Integer.class,buyer)).isZero();
        for(String key:java.util.List.of(current,remote))
            mvc.perform(get("/api/auth/me").header("Authorization",key)).andExpect(status().isUnauthorized());
        assertThat(accounts.passwords.matches("sample-pass-2",accounts.lock(buyer))).isTrue();
    }

    @Test void closuresAndSignalsRetainTransactionAndRequireIndependentDecision() throws Exception {
        jdbc.update("UPDATE products SET price=0.50 WHERE id=?",product);
        String owner=token(seller);
        for(int i=0;i<2;i++)mvc.perform(post("/api/safety/risks/check").header("Authorization",owner)).andExpect(status().isOk());
        long risk=jdbc.queryForObject("SELECT id FROM account_risk_cases WHERE user_id=?",Long.class,seller);
        for(long id:java.util.List.of(buyer,seller,outsider)){
            jdbc.update("UPDATE users SET password_hash=? WHERE id=?",accounts.passwords.encode("test-password"),id);
            if(id!=seller)jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES(?,3)",id);
        }
        String first=token(buyer), independent=token(outsider);
        String path="/api/safety/risks/"+risk;
        String[] keys={owner,first,owner,first,independent};
        String[] actions={"WARNED","WARNED","APPEALED","REVERSED","REVERSED"};
        for(int i=0;i<actions.length;i++){
            String body="{\"password\":\"test-password\",\"action\":\""+actions[i]+"\",\"reason\":\"synthetic review\"}";
            mvc.perform(post(path).header("Authorization",keys[i]).contentType("application/json").content(body))
                .andExpect(status().is(i==0 || i==3?403:200));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_risk_reviews WHERE case_id=?",Integer.class,risk)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT state FROM account_risk_cases WHERE id=?",String.class,risk)).isEqualTo("REVERSED");
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id=?",String.class,reservation)).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM punishments WHERE user_id=?",Integer.class,seller)).isZero();
    }
}
