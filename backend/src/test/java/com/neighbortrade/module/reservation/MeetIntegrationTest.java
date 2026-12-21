package com.neighbortrade.module.reservation;

import com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest;
import com.neighbortrade.module.reservation.service.MeetController.Input;
import com.neighbortrade.support.CompletedTradeFixture;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class MeetIntegrationTest extends CompletedTradeFixture {
    @Autowired ObjectMapper mapper;
    long slot;
    @AfterEach void cleanProofs(){
        jdbc.update("DELETE FROM meet_proofs WHERE reservation_id=?",reservation);
        for(long thread:jdbc.queryForList("SELECT id FROM chat_threads WHERE a=? OR b=?",Long.class,buyer,buyer)){
            jdbc.update("DELETE FROM chat_events WHERE thread_id=?",thread);
            jdbc.update("DELETE FROM chat_messages WHERE thread_id=?",thread);
            jdbc.update("DELETE FROM chat_members WHERE thread_id=?",thread);
            jdbc.update("DELETE FROM chat_threads WHERE id=?",thread);
        }
    }
    long active(int version){
        var row=agreements.create(actor(buyer),reservation,new CreateTradeArrangementRequest(version,"IN_PERSON",
            Instant.now().plusSeconds(300),"公共交接点"+version,null,null,null,null));
        agreements.confirm(actor(buyer),row.id());
        agreements.confirm(actor(seller),row.id());
        return row.id();
    }
    JsonNode send(long user,long root,Input request,int http)throws Exception{
        var response=mvc.perform(post("/api/my/meet/"+root).header("Authorization",token(user))
            .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(request))).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(http);
        return mapper.readTree(response.getContentAsByteArray()).path("data");
    }
    Input issue()throws Exception{
        var q=send(buyer,reservation,new Input(slot,"ISSUE",null,null),200);
        return new Input(slot,"CONSUME",q.path("code").asText(),q.path("challenge").asText());
    }
    @Test void consumeTwiceHasOneRecordAndNoCompletion()throws Exception{
        slot=active(0);var req=issue();
        var status=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/my/meet/"+reservation)
            .header("Authorization",token(buyer))).andReturn().getResponse();
        assertThat(status.getStatus()).isEqualTo(200);
        assertThat(status.getContentAsString()).doesNotContain("\"digest\"","\"challenge\"",req.challenge());
        send(buyer,reservation,req,409);
        send(outsider,reservation,req,403);
        send(seller,reservation+500,req,404);
        var shown=send(seller,reservation,new Input(slot,"PREVIEW",req.code(),null),200);
        assertThat(shown.path("result").asText()).isEqualTo("READY");
        var results=race(()->send(seller,reservation,req,200),()->send(seller,reservation,req,200));
        assertThat(results.get(0)).isEqualTo(results.get(1));
        assertThat(count("SELECT COUNT(*) FROM meet_proofs WHERE consumed IS NOT NULL AND digest IS NULL AND reservation_id=?",reservation)).isOne();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE notification_type='MEET_VERIFIED' AND business_id=?",reservation)).isEqualTo(2);
        assertThat(reservationStatus()).isEqualTo("ACCEPTED");
    }
    @Test void attemptsAndRefreshAreBounded()throws Exception{
        slot=active(0);var req=issue();
        send(buyer,reservation,new Input(slot,"ISSUE",null,null),409);
        for(int i=0;i<5;i++)assertThat(send(seller,reservation,new Input(slot,"PREVIEW","bad",null),200).path("result").asText()).isEqualTo("INVALID");
        send(seller,reservation,req,409);
        assertThat(count("SELECT COUNT(*) FROM meet_proofs WHERE attempts=5 AND consumed IS NULL AND reservation_id=?",reservation)).isOne();
    }
    @Test void expiredOrSupersededChallengeRejected()throws Exception{
        slot=active(0);var old=issue();
        jdbc.update("UPDATE meet_proofs SET issued=UTC_TIMESTAMP()-INTERVAL 6 MINUTE,expires=UTC_TIMESTAMP()-INTERVAL 1 MINUTE WHERE reservation_id=?",reservation);
        send(seller,reservation,old,409);
        var fresh=issue();
        assertThat(send(seller,reservation,old,200).path("result").asText()).isEqualTo("INVALID");
        active(1);
        send(seller,reservation,fresh,409);
    }
    @Test void refreshAndConfirmRaceHasOneWinner() throws Exception {
        slot=active(0);
        var req=issue();
        jdbc.update("UPDATE meet_proofs SET issued=UTC_TIMESTAMP()-INTERVAL 8 SECOND WHERE reservation_id=?",reservation);
        java.util.function.Function<Input,Integer> submit=input->{
            try {
                var r=mvc.perform(post("/api/my/meet/"+reservation).header("Authorization",token(
                    input.action().equals("ISSUE")?buyer:seller)).contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsBytes(input))).andReturn().getResponse();
                if(r.getStatus()==409)return 0;
                assertThat(r.getStatus()).isEqualTo(200);
                return "INVALID".equals(mapper.readTree(r.getContentAsByteArray()).path("data").path("result").asText())?0:1;
            }catch(Exception ex){throw new IllegalStateException(ex);}
        };
        var results=race(()->submit.apply(req),()->submit.apply(new Input(slot,"ISSUE",null,null)));
        assertThat(results).containsExactlyInAnyOrder(1,0);
        assertThat(count("SELECT COUNT(*) FROM meet_proofs WHERE reservation_id=?",reservation)).isOne();
        assertThat(count("SELECT COUNT(*) FROM meet_proofs WHERE reservation_id=? AND consumed IS NOT NULL",reservation)).isEqualTo((Integer)results.get(0));
    }
    @Test void cancellationSerializesWithConsumption()throws Exception{
        slot=active(0);var req=issue();
        var results=race(()->cancellations.create(actor(buyer),reservation,"取消演示交接"),
            ()->mvc.perform(post("/api/my/meet/"+reservation).header("Authorization",token(seller))
            .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(req))).andReturn().getResponse().getStatus());
        assertThat(reservationStatus()).isEqualTo("CANCEL_PENDING");
        assertThat(results.get(1)).isIn(200,409);
        assertThat(count("SELECT COUNT(*) FROM meet_proofs WHERE consumed IS NOT NULL AND reservation_id=?",reservation)).isEqualTo(results.get(1).equals(200)?1:0);
        assertThat(count("SELECT COUNT(*) FROM meet_proofs WHERE digest IS NOT NULL AND reservation_id=?",reservation)).isZero();
    }
}
