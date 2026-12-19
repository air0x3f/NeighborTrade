package com.neighbortrade.module.chat;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import com.neighbortrade.support.CompletedTradeFixture;
import com.neighbortrade.module.dispute.service.GovernanceCaseService;
import com.neighbortrade.module.dispute.service.EvidenceService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static com.neighbortrade.module.chat.ChatStore.*;
import static com.neighbortrade.module.chat.ChatSafety.*;

class ChatIntegrationTest extends CompletedTradeFixture {
    @Autowired ChatStore s;
    @Autowired ChatMessages chat;
    @Autowired ChatSafety safety;
    @Autowired ChatSocket socket;
    @Autowired GovernanceCaseService cases;
    @Autowired EvidenceService evidence;
    @AfterEach void purge(){
        for(long id:List.of(buyer,seller,outsider)){
            jdbc.update("DELETE FROM chat_audit WHERE actor=?",id);
            for(long report:jdbc.queryForList("SELECT id FROM chat_reports WHERE reporter=?",Long.class,id)){
                cleanNotices("USER",id);
                jdbc.update("DELETE FROM chat_audit WHERE report_id=?",report);
                jdbc.update("DELETE FROM chat_records WHERE report_id=?",report);
                jdbc.update("DELETE FROM chat_reports WHERE id=?",report);
            }
            jdbc.update("DELETE FROM chat_events WHERE recipient=?",id);
            jdbc.update("DELETE FROM chat_settings WHERE user_id=?",id);
            jdbc.update("DELETE FROM chat_blocks WHERE owner=? OR peer=?",id,id);
            jdbc.update("DELETE FROM user_follows WHERE follower_id=? OR target_id=?",id,id);
        }
        for(long thread:jdbc.queryForList("SELECT id FROM chat_threads WHERE a=? OR b=? OR a=? OR b=?",Long.class,buyer,buyer,seller,seller)){
            jdbc.update("DELETE FROM chat_records WHERE message_id IN (SELECT id FROM chat_messages WHERE thread_id=?)",thread);
            jdbc.update("DELETE FROM chat_media WHERE message_id IN (SELECT id FROM chat_messages WHERE thread_id=?)",thread);
            jdbc.update("DELETE FROM chat_messages WHERE thread_id=? ORDER BY seq DESC",thread);
            jdbc.update("DELETE FROM chat_members WHERE thread_id=?",thread);
            jdbc.update("DELETE FROM chat_threads WHERE id=?",thread);
        }
    }
    AuthenticatedUser admin(long user){return new AuthenticatedUser(user,"admin","admin",Set.of("ADMIN"));}
    ChatMessages.Draft draft(String text){return new ChatMessages.Draft(UUID.randomUUID().toString(),text,null,null,null,false);}
    Map<String,Object> send(String content){return chat.send(actor(buyer),seller,draft(content),null);}
    void denied(org.assertj.core.api.ThrowableAssert.ThrowingCallable fn){assertThatThrownBy(fn).isInstanceOf(ApiException.class);}
    Selection select(){return new Selection(buyer,List.of(1L),"需要核验","FRAUD",false);}
    List<Map<String,Object>> all(){return chat.messages(buyer,seller,Long.MAX_VALUE,0);}
    int size(){return all().size();}
    @Test void noBlankThreadOrSelfContact(){
        assertThat(chat.state(buyer,seller)).doesNotContainKey("id");
        assertThat(chat.inbox(buyer,"",false,0,false)).isEmpty();
        denied(()->send("　 \n "));denied(()->send("a".repeat(2001)));
        denied(()->chat.send(actor(buyer),buyer,draft("self"),null));
        assertThat(s.thread(buyer,seller,false)).isNull();
    }
    @Test void simultaneousOppositeSendsShareOneOrderedStream()throws Exception{
        var r=race(()->send("a"),()->chat.send(actor(seller),buyer,draft("b"),null));
        assertThat(r).allMatch(x->x instanceof Map);
        assertThat(all()).extracting(x->num(x,"seq")).containsExactly(2L,1L);
        assertThat(chat.unread(seller)).isOne();assertThat(chat.unread(buyer)).isOne();
        assertThat(chat.messages(buyer,outsider,99,0)).isEmpty();
    }
    @Test void retriesAndConflict()throws Exception{
        var d=draft("退避重试");
        var results=race(()->chat.send(actor(buyer),seller,d,null),()->chat.send(actor(buyer),seller,d,null));
        assertThat(results.get(0).toString()).isNotBlank();assertThat(size()).isOne();
        denied(()->chat.send(actor(buyer),seller,new ChatMessages.Draft(d.request(),"changed",null,null,null,false),null));
        assertThat(all().get(0).get("body")).isEqualTo("退避重试");
    }
    @Test void textAndCursorPagination(){
        send("中文🌿".repeat(600));send("second");send("third");
        assertThat(chat.messages(seller,buyer,3,0)).hasSize(2);
        assertThat(chat.messages(seller,buyer,99,1)).hasSize(2);
        assertThat(chat.search(seller,null,"中文","TEXT",LocalDate.now().minusDays(2),null,0)).hasSize(1);
        assertThat(chat.search(outsider,null,"中文","",null,null,0)).isEmpty();
        assertThat(chat.inbox(seller,"",true,0,false)).hasSize(1);
    }
    @Test void recallAndReceiptRace()throws Exception{
        send("撤回");
        race(()->{chat.recall(buyer,seller,1);return true;},()->{s.mark(seller,List.of(new Cursor(buyer,1,true)));return true;});
        assertThat(all().get(0).get("body")).isNull();assertThat(chat.unread(seller)).isZero();
        assertThat(chat.search(buyer,seller,"撤回","",null,null,0)).isEmpty();
    }
    @Test void boundaryAndConcurrentRecall()throws Exception{
        send("x");send("y");long thread=s.thread(buyer,seller,false);
        jdbc.update("UPDATE chat_messages SET sent=UTC_TIMESTAMP(3)-INTERVAL 115 SECOND WHERE thread_id=? AND seq=1",thread);
        var result=race(()->{chat.recall(buyer,seller,1);return true;},()->{chat.recall(buyer,seller,1);return true;});
        assertThat(result).containsOnly(true);
        jdbc.update("UPDATE chat_messages SET sent=UTC_TIMESTAMP(3)-INTERVAL 120 SECOND WHERE thread_id=? AND seq=2",thread);
        denied(()->chat.recall(buyer,seller,2));denied(()->chat.recall(seller,buyer,2));
        assertThat(chat.unread(seller)).isOne();
    }
    @Test void readAndDeliveryAreIndependent(){
        send("a");send("b");
        s.mark(seller,List.of(new Cursor(buyer,2,false)));
        assertThat(num(chat.state(buyer,seller),"delivered")).isEqualTo(2);
        assertThat(chat.unread(seller)).isEqualTo(2);
        s.mark(seller,List.of(new Cursor(buyer,2,true)));s.mark(seller,List.of(new Cursor(buyer,1,true)));
        assertThat(num(chat.state(buyer,seller),"peerRead")).isEqualTo(2);
        denied(()->s.mark(seller,List.of(new Cursor(buyer,3,true))));
        s.save(seller,new Preferences("ALL",false,true,true,true,false,List.of("好"),0));
        assertThat(chat.state(buyer,seller).get("peerRead")).isNull();
        assertThat(s.settings(seller).phrases()).containsExactly("好");
        assertThat(s.settings(buyer).phrases()).isEmpty();
        denied(()->s.save(seller,new Preferences("ALL",true,true,true,true,true,List.of(),0)));
    }
    @Test void privacyFollowsLatestRelationships(){
        s.save(seller,new Preferences("MUTUAL",false,true,false,false,true,List.of(),0));
        denied(()->send("a"));
        jdbc.update("INSERT INTO user_follows VALUES (?,?,UTC_TIMESTAMP(3),1,0,NULL),(?,?,UTC_TIMESTAMP(3),1,0,NULL)",buyer,seller,seller,buyer);
        send("a");s.block(seller,buyer,true);s.block(seller,buyer,false);
        denied(()->send("b"));assertThat(size()).isOne();
        s.save(seller,new Preferences("TRADE",false,true,false,false,true,List.of(),1));
        send("b");denied(()->chat.send(actor(outsider),seller,draft("c"),null));
    }
    @Test void blockDuringSendAndHistory()throws Exception{
        send("start");
        race(()->send("second"),()->{s.block(buyer,seller,true);return true;});
        denied(()->send("bad"));denied(()->chat.send(actor(seller),buyer,draft("bad"),null));
        assertThat(size()).isBetween(1,2);assertThat(reservationStatus()).isEqualTo("ACCEPTED");
        s.block(buyer,seller,false);send("again");
    }
    @Test void personalFlagsAndWakeUp(){
        send("first");
        for(String flag:List.of("pinned","muted","hidden"))s.flags(seller,buyer,flag,true);
        assertThat(chat.unread(seller)).isZero();
        assertThat(chat.inbox(seller,"",false,0,true)).hasSize(1);
        assertThat(chat.inbox(buyer,"",false,0,false)).hasSize(1);
        send("second");assertThat(chat.unread(seller)).isEqualTo(2);
        assertThat(chat.inbox(seller,"",false,0,false)).hasSize(1);
        denied(()->s.flags(seller,buyer,"other",true));
    }
    @Test void quoteBoundToConversationAndRedacted(){
        send("original");
        var d=new ChatMessages.Draft("quote-key","response",null,null,1L,false);
        denied(()->chat.send(actor(outsider),buyer,d,null));
        chat.send(actor(seller),buyer,d,null);chat.recall(buyer,seller,1);
        assertThat(all().get(0).get("quoted")).isEqualTo("原消息已撤回");
    }
    @Test void productSnapshotAndOrderAuthorization(){
        chat.send(actor(buyer),seller,new ChatMessages.Draft("card-test",null,product,null,null,true),null);
        jdbc.update("UPDATE products SET price=40 WHERE id=?",product);
        var msg=all().get(0);
        assertThat(msg.get("card").toString()).contains("20");
        assertThat(msg.get("currentPrice").toString()).startsWith("40");
        denied(()->chat.send(actor(outsider),seller,new ChatMessages.Draft("trade-test","x",null,reservation,null,false),null));
    }
    @Test void imageChecksAndEvidenceRetention()throws Exception{
        var buf=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(9,10,1),"png",buf);
        denied(()->chat.prepare(new MockMultipartFile("file","invalid".getBytes())));
        var media=chat.prepare(new MockMultipartFile("file",buf.toByteArray()));
        long id=num(chat.send(actor(buyer),seller,draft(null),media),"id");
        assertThat(chat.file(seller,id,true)).isNotEmpty();denied(()->chat.file(outsider,id,false));
        long report=safety.report(actor(seller),select());chat.recall(buyer,seller,1);denied(()->chat.file(buyer,id,true));
        safety.process(admin(outsider),report,new Resolution(0,"PROCESSING",null));
        long rec=s.count("SELECT id FROM chat_records WHERE report_id=?",report);
        assertThat(safety.picture(admin(outsider),rec)).isEqualTo(media.full());
        denied(()->safety.picture(actor(seller),rec));
    }
    @Test void reportQueueAuthorizationAndVersion()throws Exception{
        send("complaint");long id=safety.report(actor(seller),select());
        denied(()->safety.report(actor(seller),select()));
        denied(()->safety.view(admin(outsider),id,null));denied(()->safety.view(admin(buyer),id,null));
        assertThat(safety.list(actor(seller),false,"","",0)).hasSize(1);
        assertThat(safety.list(admin(outsider),true,"PENDING","FRAUD",0)).isNotEmpty();
        var claim=new Resolution(0,"PROCESSING",null);
        var results=race(()->{safety.process(admin(outsider),id,claim);return true;},()->{safety.process(admin(outsider),id,claim);return true;});
        assertThat(results.stream().filter(Boolean.TRUE::equals).count()).isOne();
        assertThat(safety.view(admin(outsider),id,null)).containsKeys("audit","records");
        safety.process(admin(outsider),id,new Resolution(1,"MORE","补充"));
        safety.supplement(actor(seller),id,"补充说明");
        safety.process(admin(outsider),id,new Resolution(3,"RESOLVED","已核实"));
        assertThat(safety.list(actor(seller),false,"","",0).get(0).get("state")).isEqualTo("RESOLVED");
    }
    @Test void competingReportNeverFreezesRedactedBody()throws Exception{
        send("protected");
        var r=race(()->safety.report(actor(seller),select()),()->{chat.recall(buyer,seller,1);return true;});
        assertThat(all().get(0).get("body")).isNull();
        if(r.get(0) instanceof Long id)assertThat(s.one("SELECT snapshot FROM chat_records WHERE report_id=?",id).get("snapshot").toString()).contains("protected");
        else assertThat(r.get(0)).isInstanceOf(ApiException.class);
    }
    long dispute(){
        long id=cases.open(actor(seller),reservation,"测试案件","核实平台材料");
        for(int i=0;i<15 && executor.runOne();i++){}
        return id;
    }
    @Test void evidenceIsScopedAndSurvivesRecall(){
        chat.send(actor(buyer),seller,new ChatMessages.Draft("case-text","case-private",null,reservation,null,false),null);
        send("unrelated");
        long id=dispute();
        assertThat(safety.candidates(actor(seller),id,"case",null,99).toString()).contains("case-private");
        denied(()->safety.candidates(actor(outsider),id,"",null,99));
        denied(()->safety.submit(actor(seller),id,new Selection(buyer,List.of(2L),"bad",null,false)));
        long proof=safety.submit(actor(seller),id,select());
        chat.recall(buyer,seller,1);
        assertThat(safety.view(actor(seller),null,proof).toString()).contains("case-private").doesNotContain("unrelated");
        assertThat(new String(evidence.download(actor(seller),proof).bytes())).contains("case-private");
        denied(()->safety.export(admin(outsider),proof));
    }
    @Test void concurrentEvidenceAndRecall()throws Exception{
        chat.send(actor(buyer),seller,new ChatMessages.Draft("case-race","verified",null,reservation,null,false),null);
        long id=dispute();
        var results=race(()->safety.submit(actor(seller),id,select()),()->{chat.recall(buyer,seller,1);return true;});
        if(results.get(0) instanceof Long proof)assertThat(safety.view(actor(buyer),null,proof).toString()).contains("verified");
        else assertThat(results.get(0)).isInstanceOf(ApiException.class);
        assertThat(all().get(0).get("body")).isNull();
    }
    @Test void ticketSingleUseBoundToJwtAndOrigin()throws Exception{
        mvc.perform(post("/api/chat/ticket")).andExpect(status().isUnauthorized());
        assertThat(ChatSocket.origin("https://example.com","other.test")).isFalse();
        assertThat(ChatSocket.origin("http://localhost:188","localhost:188")).isTrue();
        String key=socket.issue(actor(buyer),token(buyer));
        assertThat(socket.consume(key).uid()).isEqualTo(buyer);assertThat(socket.consume(key)).isNull();
        assertThat(socket.consume(socket.issue(actor(seller),token(buyer)))).isNull();
    }
    @Test void duplicateFloodAndWrongRole()throws Exception{
        for(int i=0;i<3;i++)send("相同");
        denied(()->send("相同"));assertThat(size()).isEqualTo(3);
        mvc.perform(get("/api/chat/admin/reports").header("Authorization",token(buyer))).andExpect(status().isForbidden());
        mvc.perform(get("/api/chat/unread").header("Authorization",token(seller))).andExpect(status().isOk()).andExpect(jsonPath("$.data.chat").value(3));
    }
    @Test void trustedTradeEventsNoChatUnread(){
        send("hi");arrange();
        assertThat(size()).isGreaterThan(1);assertThat(chat.unread(seller)).isOne();
        assertThat(all().get(0).get("kind")).isEqualTo("SYSTEM");
        denied(()->chat.recall(buyer,seller,num(all().get(0),"seq")));
    }

    private boolean markMyChatsRead() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/chat/read-all")
                .header("Authorization",token(seller))).andExpect(status().isOk());
        return true;
    }

    @Test void markAllRacingSendNeverHidesFutureMessages() throws Exception {
        send("first");
        var outcomes=race(()->markMyChatsRead(),()->send("racing"));
        assertThat(outcomes).noneMatch(Throwable.class::isInstance);
        long seen=num(chat.state(seller,buyer),"seen");
        assertThat(seen).isBetween(1L,2L);
        send("after");
        assertThat(chat.unread(seller)).isEqualTo(3-seen);
        markMyChatsRead();
        assertThat(chat.unread(seller)).isZero();
    }

    @Test void recallCollectsOnlyUnprotectedMedia() throws Exception {
        var buf=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(9,10,1),"png",buf);
        var media=chat.prepare(new MockMultipartFile("file",buf.toByteArray()));
        var draft=draft(null);
        long id=num(chat.send(actor(buyer),seller,draft,media),"id");
        chat.recall(buyer,seller,1);
        assertThat(s.count("SELECT COUNT(*) FROM chat_media WHERE message_id=?",id)).isZero();
        assertThat(num(chat.send(actor(buyer),seller,draft,media),"id")).isEqualTo(id);
        denied(()->chat.file(buyer,id,false));
        denied(()->chat.prepare(new MockMultipartFile("file",new byte[4194305])));
    }

    @Test void delistedProductSnapshotHiddenAcrossHistorySearchAndInbox() {
        s.save(seller,new Preferences("ALL",false,true,true,false,true,List.of(),0));
        chat.send(actor(buyer),seller,new ChatMessages.Draft("withdraw-item",null,product,null,null,true),null);
        assertThat(chat.inbox(seller,"",false,0,false).get(0).get("productId")).isNotNull();
        jdbc.update("UPDATE products SET listing_status='DELISTED' WHERE id=?",product);
        assertThat(all().get(0).get("card")).isNull();
        assertThat(chat.inbox(seller,"",false,0,false).get(0).get("productId")).isNull();
        assertThat(chat.search(seller,buyer,"","PRODUCT",null,null,0).get(0).get("body")).isNull();
    }
    @Test void onlyRecipientGetsNewMessageAlertAndDoubleBlockIsSafe() {
        send("hello");
        assertThat(s.count("SELECT COUNT(*) FROM chat_events WHERE recipient=? AND event_type='MESSAGE_CREATED'",buyer)).isZero();
        assertThat(s.count("SELECT COUNT(*) FROM chat_events WHERE recipient=? AND event_type='MESSAGE_CREATED'",seller)).isOne();
        s.block(buyer,seller,true);
        s.block(buyer,seller,true);
        denied(()->send("blocked"));
        denied(()->chat.send(actor(seller),buyer,draft("blocked"),null));
        assertThat(size()).isOne();
    }
}
