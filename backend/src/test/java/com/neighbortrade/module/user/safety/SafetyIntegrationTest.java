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

    @Test void sessionSelectionRequiresOwnershipAndFreshVerification() throws Exception {
        var current=token(buyer);
        var second=token(buyer);
        var third=token(seller);
        var person=access.loadActiveUser(buyer).orElseThrow();
        var service=new SafetyController(accounts,false);
        String password=java.util.UUID.randomUUID().toString();
        jdbc.update("UPDATE users SET password_hash=? WHERE id=?",accounts.passwords.encode(password),buyer);
        assertThat(service.reauthenticate(person,current,new SafetyController.Command(password,null,null,null,null,null)).data()).isEqualTo(true);
        for(String key:java.util.List.of(third,second,second)){
            int before=count("SELECT COUNT(*) FROM account_sessions WHERE user_id=? AND revoked_at IS NULL",buyer);
            var request=new SafetyController.Command(password,null,"ONE",accounts.jwt.sessionKey(key),null,null);
            assertThat(service.revoke(person,current,request).data()).isEqualTo(key.equals(second)&&before==2?1:0);
        }
        token(buyer);
        for(String scope:java.util.List.of("OTHERS","ALL")){
            assertThat(service.revoke(person,current,new SafetyController.Command(password,null,scope,null,null,null)).data()).isEqualTo(1);
        }
        assertThat(count("SELECT COUNT(*) FROM account_sessions WHERE user_id=? AND revoked_at IS NULL",buyer)).isZero();
        mvc.perform(get("/api/auth/me").header("Authorization",third)).andExpect(status().isOk());
    }

    private String message(java.nio.file.Path folder,String prefix) throws Exception {
        try(var files=java.nio.file.Files.list(folder)){
            var selected=files.filter(f->f.getFileName().toString().startsWith(prefix)).toList();
            assertThat(selected).hasSize(1);
            return java.nio.file.Files.readString(selected.get(0)).strip().lines().reduce((a,b)->b).orElseThrow();
        }
    }

    @Test void verifiedMailboxResetIsSingleUseAndInvalidatesSessions() throws Exception {
        var folder=java.nio.file.Files.createTempDirectory(java.nio.file.Path.of("target"),"isolated-mail-");
        try{
            var controller=new SafetyController(accounts,true,folder);
            var person=access.loadActiveUser(buyer).orElseThrow();
            String pw=java.util.UUID.randomUUID().toString(), bearer=token(buyer);
            jdbc.update("UPDATE users SET password_hash=? WHERE id=?",accounts.passwords.encode(pw),buyer);
            String email=jdbc.queryForObject("SELECT email FROM users WHERE id=?",String.class,buyer);
            var request=new SafetyController.Command(pw,null,null,null,email,null);
            var issue=new org.springframework.mock.web.MockHttpServletRequest("POST","/api/recovery/request");
            var consume=new org.springframework.mock.web.MockHttpServletRequest("POST","/api/recovery/reset");
            controller.recover(request,issue);
            controller.recover(new SafetyController.Command(null,null,null,null,"unknown@example.invalid",null),issue);
            assertThat(count("SELECT COUNT(*) FROM account_challenges WHERE user_id=?",buyer)).isZero();
            controller.verify(person,bearer,request);
            controller.verify(person,bearer,request);
            String verification=message(folder,"VERIFY");
            var confirm=new SafetyController.Command(pw,null,null,null,email,verification);
            assertThat(controller.verify(person,bearer,confirm).data()).isEqualTo(true);
            assertThat(controller.verify(person,bearer,confirm).data()).isEqualTo(false);
            controller.recover(request,issue);
            String recovery=message(folder,"RESET");
            String next=java.util.UUID.randomUUID().toString();
            assertThat(controller.recover(new SafetyController.Command(null,next,null,null,email,verification),consume).data()).isEqualTo(false);
            var reset=new SafetyController.Command(null,next,null,null,email,recovery);
            assertThat(controller.recover(reset,consume).data()).isEqualTo(true);
            assertThat(controller.recover(reset,consume).data()).isEqualTo(false);
            assertThat(accounts.passwords.matches(next,accounts.lock(buyer))).isTrue();
            mvc.perform(get("/api/auth/me").header("Authorization",bearer)).andExpect(status().isUnauthorized());
        }finally{
            try(var files=java.nio.file.Files.list(folder)){
                for(var file:files.toList())java.nio.file.Files.delete(file);
            }
            java.nio.file.Files.delete(folder);
        }
    }

    @Test void onlyExplicitDisposableCanFinishAndProtectedHistoryIsHeld(){
        for(long target:java.util.List.of(buyer,outsider)){
            String name="nt_disposable_"+java.util.UUID.randomUUID().toString().replace("-","").substring(0,16);
            jdbc.update("UPDATE users SET username=?,email=? WHERE id=?",name,name+"@example.invalid",target);
            var service=new ClosureService(accounts,name,true);
            var dryRun=service.preview(target);
            assertThat(dryRun.get("demo")).isEqualTo(true);
            // A fresh fixture that already reached its deadline, no mutation of an existing timeline.
            jdbc.update("INSERT INTO account_closures(user_id,state,requested_at,due_at) VALUES(?,'WAITING',UTC_TIMESTAMP()-INTERVAL 2 MINUTE,UTC_TIMESTAMP()-INTERVAL 1 MINUTE)",target);
            token(target);
            new ClosureService(accounts,name,false).finish();
            assertThat(count("SELECT COUNT(*) FROM account_closures WHERE active_owner=?",target)).isOne();
            service.finish();
            service.finish();
            assertThat(jdbc.queryForObject("SELECT state FROM account_closures WHERE user_id=?",String.class,target))
                .isEqualTo(target==buyer?"BLOCKED":"CLOSED");
            assertThat(count("SELECT COUNT(*) FROM account_cleanup_items i JOIN account_closures c ON c.id=i.closure_id WHERE c.user_id=?",target)).isOne();
            assertThat(count("SELECT COUNT(*) FROM account_sessions WHERE user_id=?",target)).isEqualTo(target==buyer?1:0);
        }
        assertThat(reservationStatus()).isEqualTo("ACCEPTED");
    }

    @Test void privacyAndReviewQueuesDoNotOverridePriorRestrictions() throws Exception {
        var key=token(buyer);
        mvc.perform(get("/api/safety/privacy").header("Authorization",key)).andExpect(status().isOk());
        mvc.perform(post("/api/safety/minimize").header("Authorization",key)).andExpect(status().isOk());
        mvc.perform(get("/api/safety/closure").header("Authorization",key)).andExpect(status().isOk());
        mvc.perform(get("/api/safety/risks").header("Authorization",key)).andExpect(status().isOk());
        mvc.perform(get("/api/safety/risks?page=-1").header("Authorization",key)).andExpect(status().isBadRequest());
        assertThat(RiskController.allowed("OPEN","WARNED",false,false,false)).isFalse();
        assertThat(RiskController.allowed("OPEN","UPHELD",false,true,false)).isFalse();
        assertThat(RiskController.allowed("APPEALED","WARNED",false,true,false)).isFalse();
        assertThat(RiskController.allowed("REVERSED","UPHELD",false,true,false)).isFalse();
        assertThat(RiskController.allowed("WARNED","WARNED",true,false,false)).isFalse();
        assertThat(RiskController.allowed("WARNED","APPEALED",true,false,false)).isTrue();
    }
}
