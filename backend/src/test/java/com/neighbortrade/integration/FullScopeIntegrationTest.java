package com.neighbortrade.integration;

import com.neighbortrade.support.*;
import com.neighbortrade.module.dispute.service.*;
import com.neighbortrade.module.reservation.service.*;
import com.neighbortrade.module.product.service.ProductImageStorage;
import com.neighbortrade.module.user.service.AccountAccessService;
import com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FullScopeIntegrationTest extends CompletedTradeFixture {
    @Autowired com.neighbortrade.module.notification.repository.ScheduledTaskRepository tasks;
    @Autowired com.neighbortrade.module.notification.service.NotificationService notifications;
    @Autowired GovernanceCaseService cases; @Autowired GovernanceWindowService windows; @Autowired EvidenceService evidence;
    @Autowired AppealService appeals; @Autowired PunishmentService punishments; @Autowired AssociationService associations;
    @Autowired ExchangeService exchanges; @Autowired ExchangeCoordination groups; @Autowired BusinessCalendarService calendar;
    @Autowired com.neighbortrade.module.user.service.CreditService credit;
    @Autowired AccountAccessService access; @Autowired ProductImageStorage storage;
    private long adminB,extraProduct;private final List<String> fileKeys=new ArrayList<>();
    private static final Path ROOT=Path.of("target","full-scope-images-"+UUID.randomUUID()).toAbsolutePath();
    @DynamicPropertySource static void storage(DynamicPropertyRegistry r) { r.add("neighbortrade.storage.image-root",()->ROOT.toString()); }
    @BeforeEach void administrators() {
        jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,3)",outsider);
        adminB=user();jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,3)",adminB);extraProduct=0;
    }
    private AuthenticatedUser admin(long id) { return new AuthenticatedUser(id,"admin","Fixture admin",Set.of("USER","ADMIN")); }
    private LocalDateTime now() { return jdbc.queryForObject("SELECT UTC_TIMESTAMP(3)",LocalDateTime.class); }
    private byte[] png() throws Exception { var image=new BufferedImage(24,24,BufferedImage.TYPE_INT_RGB);var buffer=new ByteArrayOutputStream();ImageIO.write(image,"png",buffer);return buffer.toByteArray(); }
    private MockMultipartFile proof() throws Exception { return new MockMultipartFile("file","proof.png","image/png",png()); }
    private long caseOpen() { return cases.open(actor(buyer),reservation,"Fixture dispute","Recorded fixture facts for both parties"); }
    private void statementsAndContacts(long c) {
        runDue();cases.statement(actor(buyer),c,"Buyer explanation");cases.statement(actor(seller),c,"Seller explanation");
        cases.contact(admin(outsider),c,buyer,"IN_APP","REACHED","Fixture contact entry; not a real external contact",now());
        cases.contact(admin(outsider),c,seller,"IN_APP","REACHED","Fixture contact entry; not a real external contact",now());
    }
    private long violation() throws Exception {
        long c=caseOpen();statementsAndContacts(c);long proof=evidence.upload(actor(buyer),c,"Fixture evidence",proof());evidence.review(admin(outsider),proof,"ACCEPTED","Fixture accepted");
        long decision=cases.decide(admin(outsider),c,buyer,"VIOLATION","Fixture decision","Reviewed fixture material, not inferred from silence");runDue();return decision;
    }
    private long temporary(long decision) { return punishments.propose(admin(outsider),buyer,decision,"FEATURE_RESTRICTION","TRADING","Fixture temporary restriction",now().minusSeconds(1),now().plusHours(2)); }
    private long prepareOffer() throws Exception {
        jdbc.update("DELETE FROM reservations WHERE id=?",reservation);reservation=0;
        extraProduct=ids.nextId();jdbc.update("INSERT INTO products(id,seller_id,category_id,title,description,price,condition_code,province_code,city_code,district_code,location_text,audit_status,listing_status) VALUES (?,?,?,'Offered product','Original offered description',15,'GOOD','310000','310100','310101','Shanghai','APPROVED','LISTED')",extraProduct,buyer,category);
        for(long p:List.of(product,extraProduct)) {
            String key="products/"+p+"/"+UUID.randomUUID()+".png";fileKeys.add(key);byte[] bytes=png();storage.store(key,bytes);
            jdbc.update("INSERT INTO product_images(id,product_id,storage_provider,object_key,mime_type,file_size_bytes,width_px,height_px,sort_order,is_cover) VALUES (?,?,'LOCAL',?,'image/png',?,24,24,0,1)",ids.nextId(),p,key,bytes.length);
        }
        return exchanges.create(actor(buyer),extraProduct,product,"One item for one item",UUID.randomUUID().toString());
    }
    private long acceptOffer() throws Exception { long proposal=prepareOffer();reservation=exchanges.accept(actor(seller),proposal);return proposal; }
    @AfterEach void extras() throws Exception {
        adminSql("DROP TRIGGER IF EXISTS test_v8_exchange_audit_failure","DROP TRIGGER IF EXISTS test_v8_evidence_failure");
        GovernanceFixtureCleanup.associationsForUsers(jdbc,List.of(buyer,seller));
        for(var row:jdbc.queryForList("SELECT * FROM exchange_proposals WHERE proposer_id=? OR counterparty_id=?",buyer,buyer)) {
            long exchange=((Number)row.get("id")).longValue();
            if(row.get("first_reservation_id")!=null)GovernanceFixtureCleanup.casesForReservation(jdbc,((Number)row.get("first_reservation_id")).longValue());
            for(String col:List.of("first_reservation_id","second_reservation_id"))if(row.get(col)!=null) {
                long leg=((Number)row.get(col)).longValue();
                if(leg!=reservation) {
                    jdbc.update("DELETE FROM reservation_snapshot_images WHERE snapshot_id IN (SELECT id FROM reservation_snapshots WHERE reservation_id=?)",leg);jdbc.update("DELETE FROM reservation_snapshots WHERE reservation_id=?",leg);
                }
            }
            jdbc.update("DELETE FROM exchange_snapshot_images WHERE snapshot_id IN (SELECT id FROM exchange_snapshots WHERE proposal_id=?)",exchange);jdbc.update("DELETE FROM exchange_snapshots WHERE proposal_id=?",exchange);
            jdbc.update("DELETE FROM exchange_proposals WHERE id=?",exchange);cleanNotices("EXCHANGE",exchange);jdbc.update("DELETE FROM audit_logs WHERE business_type='EXCHANGE' AND business_id=?",exchange);
            for(String col:List.of("first_reservation_id","second_reservation_id"))if(row.get(col)!=null && ((Number)row.get(col)).longValue()!=reservation)jdbc.update("DELETE FROM reservations WHERE id=?",row.get(col));
        }
        jdbc.update("DELETE FROM product_images WHERE product_id=?",product);
        if(extraProduct!=0) { jdbc.update("DELETE FROM product_images WHERE product_id=?",extraProduct);jdbc.update("DELETE FROM products WHERE id=?",extraProduct); }
        for(String key:fileKeys)storage.delete(key);fileKeys.clear();
    }
    @Test void legalSaturdayMakeupCountsAsAWorkingDay() { assertThat(calendar.addWorkingDays(LocalDateTime.of(2026,2,13,2,0),1)).isEqualTo(LocalDateTime.of(2026,2,14,2,0)); }
    @Test void springFestivalIsSkippedAndTheNextTuesdayCounts() { assertThat(calendar.addWorkingDays(LocalDateTime.of(2026,2,14,2,0),1)).isEqualTo(LocalDateTime.of(2026,2,24,2,0)); }
    @Test void crossYearDeadlineUsesTheFollowingYearsOfficialHolidayCalendar() { assertThat(calendar.addWorkingDays(LocalDateTime.of(2026,12,31,2,0),1)).isEqualTo(LocalDateTime.of(2027,1,4,2,0)); }
    @Test void nextYearsSundayMakeupIsIncluded() { assertThat(calendar.addWorkingDays(LocalDateTime.of(2027,1,30,2,0),1)).isEqualTo(LocalDateTime.of(2027,1,31,2,0)); }
    @Test void missingYearDoesNotFallBackToWeekdays() { assertThatThrownBy(()->calendar.addWorkingDays(LocalDateTime.of(2027,12,31,2,0),5)).isInstanceOf(ApiException.class).extracting(e->((ApiException)e).getErrorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE); }
    @Test void evidenceWindowsStartIndependentlyAtEachSuccessfulNotice() {
        long c=caseOpen();assertThat(count("SELECT COUNT(*) FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=?",c)).isZero();
        assertThat(executor.runOne()).isTrue();assertThat(count("SELECT COUNT(*) FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=?",c)).isEqualTo(1);
        assertThat(executor.runOne()).isTrue();assertThat(count("SELECT COUNT(*) FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=?",c)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM governance_windows w JOIN notifications n ON n.id=w.start_notification_id WHERE w.owner_id=? AND w.started_at=n.sent_at AND w.deadline_at=DATE_ADD(n.sent_at,INTERVAL 48 HOUR)",c)).isEqualTo(2);
    }
    @Test void unsentNoticePreventsEvidenceOrEarlyDisposition() {
        long c=caseOpen();assertThatThrownBy(()->cases.statement(actor(buyer),c,"too early")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->cases.resolveReservation(admin(outsider),c,"TERMINATE","one-sided request")).isInstanceOf(ApiException.class);assertOccupied();
    }
    @Test void outsiderAndAuditorCannotReadOrResolveCases() throws Exception {
        long c=caseOpen();long stranger=user();jdbc.update("INSERT INTO user_roles(user_id,role_id) VALUES (?,2)",stranger);
        assertThatThrownBy(()->cases.detail(actor(stranger),c)).isInstanceOf(ApiException.class);
        mvc.perform(post("/api/admin/cases/"+c+"/reservation-resolution").header("Authorization",token(stranger)).contentType("application/json").content("{\"outcome\":\"TERMINATE\",\"reason\":\"not authorized\"}")).andExpect(status().isForbidden());
    }
    @Test void noResponseNeverAutomaticallyDeterminesLiabilityOrReleasesGoods() {
        long c=caseOpen();runDue();jdbc.update("UPDATE governance_windows SET started_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 50 HOUR),original_deadline_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 2 HOUR),deadline_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 2 HOUR) WHERE owner_type='DISPUTE_CASE' AND owner_id=?",c);
        for(long w:jdbc.queryForList("SELECT id FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=?",Long.class,c))windows.expire(w);
        assertThat(count("SELECT COUNT(*) FROM case_decisions WHERE dispute_case_id=?",c)).isZero();assertThat(reservationStatus()).isEqualTo("PLATFORM_REVIEW");assertOccupied();
    }
    @Test void evidenceAndProcessingExtensionAreLimitedToOnceAnd48Hours() {
        long c=caseOpen();runDue();cases.resolveReservation(admin(outsider),c,"EXTEND","More time for materials");
        assertThat(count("SELECT COUNT(*) FROM governance_windows WHERE owner_id=? AND extension_count=1",c)).isEqualTo(2);
        assertThatThrownBy(()->cases.resolveReservation(admin(outsider),c,"EXTEND","second extension")).isInstanceOf(ApiException.class);
    }
    @Test void platformTerminationDoesNotAutomaticallyCreateResponsibilityOrPunishment() {
        long c=caseOpen();statementsAndContacts(c);cases.resolveReservation(admin(outsider),c,"TERMINATE","Both parties heard; terminate transaction only");
        assertThat(reservationStatus()).isEqualTo("FORCE_TERMINATED");assertThat(count("SELECT COUNT(*) FROM case_decisions WHERE dispute_case_id=?",c)).isZero();assertThat(count("SELECT COUNT(*) FROM punishments WHERE user_id=?",buyer)).isZero();
    }
    @Test void violationCannotBeBasedOnSilenceWithoutEvidence() {
        long c=caseOpen();statementsAndContacts(c);assertThatThrownBy(()->cases.decide(admin(outsider),c,buyer,"VIOLATION","Claimed liability","No material proof")).isInstanceOf(ApiException.class);
    }
    @Test void permanentRestrictionRequiresADifferentSecondAdministrator() throws Exception {
        long decision=violation();long penalty=punishments.propose(admin(outsider),buyer,decision,"PERMANENT_BAN","ALL","Permanent restriction proposal",now(),null);
        assertThat(access.access(buyer).canTrade()).isTrue();assertThatThrownBy(()->punishments.approve(admin(outsider),penalty,true,"self approval")).isInstanceOf(ApiException.class);
        punishments.approve(admin(adminB),penalty,true,"Independent evidence review");assertThat(access.access(buyer).limitedAccount()).isTrue();
        mvc.perform(get("/api/auth/me").header("Authorization",token(buyer))).andExpect(status().isOk());
        mvc.perform(get("/api/cases").header("Authorization",token(buyer))).andExpect(status().isOk());
    }
    @Test void pauseCannotBeApprovedByItsRequesterOrOriginalDecisionMaker() throws Exception {
        long penalty=temporary(violation());long pause=punishments.requestPause(admin(outsider),penalty,"TRADING","Independent pause review requested");
        assertThatThrownBy(()->punishments.reviewPause(admin(outsider),pause,true,"same actor",1)).isInstanceOf(ApiException.class);
        punishments.reviewPause(admin(adminB),pause,true,"Independent narrow feature relief",1);assertThat(access.access(buyer).canTrade()).isTrue();
        jdbc.update("UPDATE punishment_suspension_requests SET approved_end_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 SECOND),approved_start_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 2 SECOND),actual_started_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 2 SECOND) WHERE id=?",pause);
        assertThat(access.access(buyer).canTrade()).isFalse();punishments.expireDue();
        assertThat(count("SELECT COUNT(*) FROM punishment_action_logs WHERE suspension_request_id=? AND action_type='SUSPENSION_EXPIRED'",pause)).isEqualTo(1);
    }
    @Test void accountWideHighRiskRestrictionCannotBeLiftedByANarrowPause() throws Exception {
        long decision=violation();long penalty=punishments.propose(admin(outsider),buyer,decision,"TEMPORARY_SUSPENSION","ACCOUNT","Account protection",now(),now().plusHours(2));
        assertThatThrownBy(()->punishments.requestPause(admin(outsider),penalty,"TRADING","attempt broad bypass")).isInstanceOf(ApiException.class);
    }
    @Test void appealMustWaitForSuccessfulDecisionNotice() throws Exception {
        long c=caseOpen();statementsAndContacts(c);long d=cases.decide(admin(outsider),c,buyer,"NO_VIOLATION","No violation","Both statements considered");
        assertThatThrownBy(()->appeals.submit(actor(buyer),d,"appeal before delivery")).isInstanceOf(ApiException.class);runDue();assertThat(appeals.submit(actor(buyer),d,"request review")).isPositive();
    }
    @Test void appealDecisionIsIndependentAndRevokesOnlyLinkedPenaltyWithHistoryPreserved() throws Exception {
        long decision=violation();long penalty=temporary(decision);long appeal=appeals.submit(actor(buyer),decision,"Challenge responsibility");
        assertThatThrownBy(()->appeals.review(admin(outsider),appeal,"REVOKE",null,"self review","basis")).isInstanceOf(ApiException.class);
        assertThat(credit.mine(actor(buyer)).currentViolations()).isEqualTo(1);
        long replacement=appeals.review(admin(adminB),appeal,"REVOKE",null,"New assessment revokes responsibility","Independent reassessment of all material");
        assertThat(credit.mine(actor(buyer)).currentViolations()).isZero();
        assertThat(credit.mine(actor(buyer)).historicalDecisions()).isEqualTo(2);
        assertThat(replacement).isPositive();assertThat(access.access(buyer).canTrade()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM punishments WHERE id=?",String.class,penalty)).isEqualTo("REVOKED");
        assertThat(count("SELECT COUNT(*) FROM case_decisions WHERE id=?",decision)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM punishment_action_logs WHERE punishment_id=? AND action_type='REVOKED'",penalty)).isEqualTo(1);
    }
    @Test void newEvidenceReviewRequiresBothResponseWindowsBeforeFinalDecision() throws Exception {
        long decision=violation();long appeal=appeals.submit(actor(buyer),decision,"Request review");appeals.review(admin(adminB),appeal,"UPHOLD",null,"Initial appeal upheld","Initial material assessed");
        long c=jdbc.queryForObject("SELECT dispute_case_id FROM case_decisions WHERE id=?",Long.class,decision);Thread.sleep(2);
        long proof=evidence.uploadReview(actor(buyer),c,"Newly obtained evidence",now(),proof());
        long review=appeals.requestReexam(actor(buyer),appeal,"Important new evidence","Not reviewed previously",now(),"Obtained today",List.of(proof));
        assertThat(cases.reviewKind(actor(buyer),review)).isEqualTo("REEXAMINATION");
        appeals.acceptReexam(admin(adminB),review,true,"New evidence accepted");runDue();
        assertThatThrownBy(()->appeals.resolveReexam(admin(adminB),review,"REVOKE",null,"too early","basis")).isInstanceOf(ApiException.class);
        appeals.reply(actor(seller),review,"Counterparty response");appeals.advanceResponses(review);runDue();appeals.reply(actor(buyer),review,"Applicant follow-up response");
        long replacement=appeals.resolveReexam(admin(adminB),review,"REVOKE",null,"Review changes responsibility","New evidence and both responses assessed");assertThat(replacement).isPositive();
    }
    @Test void proposedExchangeDoesNotOccupyEitherProductAndSnapshotsSurviveEdits() throws Exception {
        long proposal=prepareOffer();assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id=?",product)).isZero();
        jdbc.update("UPDATE products SET title='Changed title',updated_at=DATE_ADD(updated_at,INTERVAL 1 SECOND) WHERE id=?",extraProduct);
        assertThat(jdbc.queryForObject("SELECT title FROM exchange_snapshots WHERE proposal_id=? AND side='OFFERED'",String.class,proposal)).isEqualTo("Offered product");
        assertThatThrownBy(()->exchanges.accept(actor(seller),proposal)).isInstanceOf(ApiException.class);assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id=?",product)).isZero();
    }
    @Test void acceptingExchangeOccupiesBothGoodsAndBlocksSingleLegActions() throws Exception {
        long proposal=acceptOffer();var row=jdbc.queryForMap("SELECT * FROM exchange_proposals WHERE id=?",proposal);long partner=((Number)row.get("second_reservation_id")).longValue();
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE status='ACCEPTED' AND product_id IN (?,"+extraProduct+")",product)).isEqualTo(2);
        assertThatThrownBy(()->reservationService.withdraw(actor(buyer),reservation,"single leg")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->cancellations.create(actor(seller),partner,"single leg")).isInstanceOf(ApiException.class);
    }
    @Test void exchangeCancellationReleasesBothGoodsAtomically() throws Exception {
        long proposal=acceptOffer();var request=cancellations.create(actor(buyer),reservation,"Cannot exchange");
        assertThat(jdbc.queryForObject("SELECT status FROM exchange_proposals WHERE id=?",String.class,proposal)).isEqualTo("CANCEL_PENDING");
        cancellations.resolve(actor(seller),request.id(),"APPROVED",null);assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id IN (?,"+extraProduct+") AND active_product_id IS NOT NULL",product)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM exchange_proposals WHERE id=?",String.class,proposal)).isEqualTo("CANCELLED");
    }
    @Test void completingExchangeSellsBothGoodsButOnlyOneReviewPerParty() throws Exception {
        long proposal=acceptOffer();arrange();String context=context();completions.confirm(actor(buyer),reservation,context);completions.confirm(actor(seller),reservation,context);
        assertThat(count("SELECT COUNT(*) FROM products WHERE id IN (?,"+extraProduct+") AND listing_status='SOLD'",product)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM exchange_proposals WHERE id=?",String.class,proposal)).isEqualTo("COMPLETED");
        reviews.create(actor(buyer),reservation,5,"completed exchange");long partner=jdbc.queryForObject("SELECT second_reservation_id FROM exchange_proposals WHERE id=?",Long.class,proposal);
        assertThatThrownBy(()->reviews.create(actor(buyer),partner,5,"duplicate second leg")).isInstanceOf(ApiException.class);
    }
    @Test void normalReservationAndExchangeAcceptanceCannotBothWin() throws Exception {
        long proposal=prepareOffer();var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);var normalId=new java.util.concurrent.atomic.AtomicLong();
        try {
            Future<Boolean> a=pool.submit(()->{start.await();try { reservation=exchanges.accept(actor(seller),proposal);return true; } catch(ApiException e) { return false; }});
            Future<Boolean> b=pool.submit(()->{start.await();try { normalId.set(reservationService.create(actor(outsider),product,"ordinary reservation").summary().id());return true; } catch(ApiException e) { return false; }});
            start.countDown();assertThat(List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
            if(normalId.get()!=0)reservation=normalId.get();assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id=? AND active_product_id IS NOT NULL",product)).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }
    private long primaryPermanent() throws Exception {
        long d=violation();long penalty=punishments.propose(admin(outsider),buyer,d,"PERMANENT_BAN","ALL","Fixture primary permanent ban",now(),null);punishments.approve(admin(adminB),penalty,true,"Independent approval");return penalty;
    }
    private long associationOpen() throws Exception { primaryPermanent();return associations.open(admin(outsider),buyer,seller,"PHONE","Verified historical phone evidence to investigate","Human-verifiable fixture documents, not an IP inference"); }
    private void associationMaterials(long id) throws Exception {
        runDue();evidence.associationStatement(actor(buyer),id,"Primary account statement");evidence.associationStatement(actor(seller),id,"Suspected account statement");
        long proof=evidence.uploadAssociation(actor(seller),id,"Supporting fixture document",null,proof());evidence.review(admin(outsider),proof,"ACCEPTED","Fixture material accepted for investigation");
    }
    @Test void associationCannotBeStartedUsingOnlyIpOrDevice() throws Exception {
        primaryPermanent();assertThatThrownBy(()->associations.open(admin(outsider),buyer,seller,"IP","same address","IP only")).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM account_association_cases WHERE suspected_user_id=?",seller)).isZero();
    }
    @Test void associationTemporaryReviewAndRestrictionCanExtendOnceButNeverPast96Hours() throws Exception {
        long c=associationOpen();assertThat(access.access(seller).canTrade()).isFalse();associations.extend(admin(adminB),c,48,"Additional verification required");
        assertThat(count("SELECT COUNT(*) FROM governance_windows WHERE owner_id=? AND phase='ASSOCIATION_REVIEW' AND deadline_at=DATE_ADD(started_at,INTERVAL 96 HOUR)",c)).isEqualTo(1);
        assertThatThrownBy(()->associations.extend(admin(adminB),c,48,"third review interval")).isInstanceOf(ApiException.class);
        long window=jdbc.queryForObject("SELECT id FROM governance_windows WHERE owner_id=? AND phase='ASSOCIATION_REVIEW'",Long.class,c);
        assertThatThrownBy(()->windows.extend(admin(adminB),window,48,"bypass through generic endpoint")).isInstanceOf(ApiException.class);
    }
    @Test void successfulAssociationAppealRestoresNewAccountButPreservesOriginalPermanentPenalty() throws Exception {
        long c=associationOpen();associationMaterials(c);associations.decide(admin(adminB),c,true,"Reviewed phone/email history and both statements");runDue();
        long penalty=jdbc.queryForObject("SELECT id FROM punishments WHERE user_id=? AND scope_detail=? AND punishment_type='PERMANENT_BAN'",Long.class,seller,"ASSOCIATION:"+c);
        punishments.approve(admin(outsider),penalty,true,"Independent permanent review");assertThat(access.access(seller).canTrade()).isFalse();
        long appeal=associations.appeal(actor(seller),c,"This association is incorrect");associations.reviewAppeal(admin(outsider),appeal,"REVOKE","Independent reassessment rejects association");
        assertThat(access.access(seller).canTrade()).isTrue();assertThat(access.access(buyer).canTrade()).isFalse();
        assertThat(count("SELECT COUNT(*) FROM punishments WHERE user_id=? AND is_permanent=1 AND status='ACTIVE'",buyer)).isEqualTo(1);
    }
    @Test void associationNewEvidenceReexaminationPreservesBilateralResponseRights() throws Exception {
        long c=associationOpen();associationMaterials(c);associations.decide(admin(adminB),c,true,"Initial association determination");runDue();
        long appeal=associations.appeal(actor(seller),c,"Review association");associations.reviewAppeal(admin(outsider),appeal,"UPHOLD","Existing material initially upheld");
        long proof=evidence.uploadAssociation(actor(seller),c,"New verified historical document",now(),proof());
        long review=associations.requestReexam(actor(seller),appeal,"Important new material","Previously unavailable original document",now(),"Obtained today",List.of(proof));
        assertThat(cases.reviewKind(actor(seller),review)).isEqualTo("ACCOUNT_ASSOCIATION_REEXAMINATION");
        associations.acceptReexam(admin(outsider),review,true,"Review new material");runDue();
        assertThatThrownBy(()->associations.resolveReexam(admin(outsider),review,"REVOKE","too early")).isInstanceOf(ApiException.class);
        evidence.associationReviewReply(actor(buyer),review,"COUNTERPARTY_REPLY","Primary account response");associations.advanceResponses(review);runDue();
        evidence.associationReviewReply(actor(seller),review,"APPLICANT_REPLY","Applicant supplemental response");associations.resolveReexam(admin(outsider),review,"REVOKE","New evidence disproves association");
        assertThat(access.access(seller).canTrade()).isTrue();assertThat(access.access(buyer).canTrade()).isFalse();
    }
    @Test void exchangeCreationReplayDoesNotDuplicateSnapshotsOrOccupyProducts() throws Exception {
        long proposal=prepareOffer();String key=jdbc.queryForObject("SELECT idempotency_key FROM exchange_proposals WHERE id=?",String.class,proposal);
        assertThat(exchanges.create(actor(buyer),extraProduct,product,"One item for one item",key)).isEqualTo(proposal);
        assertThat(count("SELECT COUNT(*) FROM exchange_snapshots WHERE proposal_id=?",proposal)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id=?",product)).isZero();
    }
    @Test void exchangeAcceptanceRollsBackBothLegsWhenAuditInsertFails() throws Exception {
        long proposal=prepareOffer();adminSql("CREATE TRIGGER test_v8_exchange_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action_type='EXCHANGE_ACCEPTED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V8 atomicity injection'; END IF; END");
        try { assertThatThrownBy(()->exchanges.accept(actor(seller),proposal)).isInstanceOf(RuntimeException.class); }
        finally { adminSql("DROP TRIGGER IF EXISTS test_v8_exchange_audit_failure"); }
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id IN (?,"+extraProduct+")",product)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM exchange_proposals WHERE id=?",String.class,proposal)).isEqualTo("OFFERED");
        assertThat(count("SELECT COUNT(*) FROM exchange_snapshots WHERE proposal_id=?",proposal)).isEqualTo(2);
    }
    @Test void platformTerminationOfExchangeReleasesBothLegsWithoutInferringResponsibility() throws Exception {
        long proposal=acceptOffer();long c=caseOpen();statementsAndContacts(c);cases.resolveReservation(admin(outsider),c,"TERMINATE","Terminate complete exchange after hearing both parties");
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id IN (?,"+extraProduct+") AND status='FORCE_TERMINATED'",product)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM exchange_proposals WHERE id=?",String.class,proposal)).isEqualTo("FORCE_TERMINATED");
        assertThat(count("SELECT COUNT(*) FROM case_decisions WHERE dispute_case_id=?",c)).isZero();
    }
    @Test void expiredGovernanceLeaseRollsBackSentAttemptAndDeadlineTogether() {
        long c=caseOpen();var claim=tasks.claimDue("v8-stale",60).orElseThrow();
        jdbc.update("UPDATE scheduled_tasks SET lease_expires_at=DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 1 SECOND) WHERE id=?",claim.id());
        assertThatThrownBy(()->notifications.send(claim)).isInstanceOf(com.neighbortrade.module.notification.service.NotificationDeliverySupport.StaleLease.class);
        assertThat(jdbc.queryForObject("SELECT delivery_status FROM notifications WHERE id=?",String.class,claim.businessId())).isEqualTo("PENDING");
        assertThat(count("SELECT COUNT(*) FROM notification_delivery_attempts WHERE notification_id=?",claim.businessId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=?",c)).isZero();
    }
    @Test void userProfileWritesOnlyTheAuthenticatedUsersDisplayNameAndBio() throws Exception {
        String other=jdbc.queryForObject("SELECT display_name FROM users WHERE id=?",String.class,seller);
        mvc.perform(put("/api/auth/profile").header("Authorization",token(buyer)).contentType("application/json").content("{\"displayName\":\"Updated fixture name\",\"bio\":\"Fixture bio\",\"userId\":\""+seller+"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.displayName").value("Updated fixture name"));
        assertThat(jdbc.queryForObject("SELECT display_name FROM users WHERE id=?",String.class,seller)).isEqualTo(other);
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_type='USER' AND business_id=? AND action_type='USER_PROFILE_UPDATED'",buyer)).isEqualTo(1);
    }


    @Test void supersededViolationCannotCreateAnotherPunishment() throws Exception {
        long decision=violation();long appeal=appeals.submit(actor(buyer),decision,"Challenge obsolete basis");
        appeals.review(admin(adminB),appeal,"REVOKE",null,"Responsibility revoked","All material reassessed");
        long before=count("SELECT COUNT(*) FROM punishments WHERE user_id=?",buyer);
        assertThatThrownBy(()->temporary(decision)).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM punishments WHERE user_id=?",buyer)).isEqualTo(before);
        assertThat(credit.mine(actor(buyer)).currentViolations()).isZero();
    }
    private long reviewRound(long appeal,long caseId,long reviewer,String outcome,String result) throws Exception {
        Thread.sleep(2);long proof=evidence.uploadReview(actor(buyer),caseId,"New material for an independent review round",now(),proof());
        long id=appeals.requestReexam(actor(buyer),appeal,"Review this new material","New independent source",now(),"Obtained for this round",List.of(proof));
        appeals.acceptReexam(admin(reviewer),id,true,"Review accepted");runDue();appeals.reply(actor(seller),id,"Counterparty response");appeals.advanceResponses(id);runDue();appeals.reply(actor(buyer),id,"Applicant supplemental response");
        appeals.resolveReexam(admin(reviewer),id,outcome,result,"Round result after both replies","Reviewed original and new evidence");return id;
    }
    @Test void threeChangingReexaminationRoundsFollowTheLatestDecision() throws Exception {
        long decision=violation();long appeal=appeals.submit(actor(buyer),decision,"Review initial responsibility");appeals.review(admin(adminB),appeal,"UPHOLD",null,"Initial result upheld","Initial basis");
        long c=jdbc.queryForObject("SELECT dispute_case_id FROM case_decisions WHERE id=?",Long.class,decision);
        long a=reviewRound(appeal,c,adminB,"REVOKE",null);long b=reviewRound(appeal,c,outsider,"MODIFY","VIOLATION");long d=reviewRound(appeal,c,adminB,"REVOKE",null);runDue();
        assertThat(count("SELECT COUNT(*) FROM reexaminations WHERE appeal_id=? AND status='COMPLETED'",appeal)).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM case_decisions WHERE dispute_case_id=?",c)).isEqualTo(4);
        assertThat(credit.mine(actor(buyer)).currentViolations()).isZero();
        for(long review:List.of(a,b,d))assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_type='REEXAMINATION' AND business_id=? AND notification_type='REEXAMINATION_DECIDED' AND delivery_status='SENT'",review)).isEqualTo(2);
    }
    @Test void aSecondActiveReviewCannotBeOpenedOnTheSameResponsibilityChain() throws Exception {
        long decision=violation();long appeal=appeals.submit(actor(buyer),decision,"Review");appeals.review(admin(adminB),appeal,"UPHOLD",null,"Upheld","Basis");
        long c=jdbc.queryForObject("SELECT dispute_case_id FROM case_decisions WHERE id=?",Long.class,decision);Thread.sleep(2);
        long a=evidence.uploadReview(actor(buyer),c,"First new source",now(),proof()),b=evidence.uploadReview(actor(buyer),c,"Second new source",now(),proof());
        appeals.requestReexam(actor(buyer),appeal,"First request","First new source",now(),"Obtained now",List.of(a));
        assertThatThrownBy(()->appeals.requestReexam(actor(buyer),appeal,"Overlapping request","Second new source",now(),"Obtained now",List.of(b))).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM reexaminations WHERE appeal_id=?",appeal)).isEqualTo(1);
    }
    @Test void evidenceReviewReplayCannotWriteAContradictoryAudit() throws Exception {
        long c=caseOpen();runDue();long proof=evidence.upload(actor(buyer),c,"Fixture source",proof());
        evidence.review(admin(outsider),proof,"ACCEPTED","Reviewed original");evidence.review(admin(outsider),proof,"ACCEPTED","Identical result retry");
        assertThatThrownBy(()->evidence.review(admin(outsider),proof,"REJECTED","Contradictory late retry")).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM audit_logs WHERE business_type='EVIDENCE' AND business_id=? AND action_type='CASE_EVIDENCE_REVIEWED'",proof)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM evidences WHERE id=?",String.class,proof)).isEqualTo("ACCEPTED");
    }
    @Test void exchangeHistoryCanReadBeyondOneHundredRecordsWithoutLeakingOtherUsers() throws Exception {
        prepareOffer();for(int i=0;i<100;i++)exchanges.create(actor(buyer),extraProduct,product,"History sample "+i,UUID.randomUUID().toString());
        var page=exchanges.mine(actor(buyer),2,50);assertThat(page.totalElements()).isEqualTo(101);assertThat(page.content()).hasSize(1);
        assertThat(exchanges.mine(actor(outsider),0,50).content()).isEmpty();assertThatThrownBy(()->exchanges.mine(actor(buyer),-1,50)).isInstanceOf(ApiException.class);
    }
    @Test void associationReviewApiPreservesBasisAndPublishesBothFinalNotices() throws Exception {
        long c=associationOpen();associationMaterials(c);associations.decide(admin(adminB),c,true,"Initial determination");runDue();long appeal=associations.appeal(actor(seller),c,"Independent review requested");
        mvc.perform(post("/api/admin/association-appeals/"+appeal+"/review").header("Authorization",token(outsider)).contentType("application/json").content("{\"outcome\":\"REVOKE\",\"reason\":\"New finding\",\"basis\":\"Distinct preserved evidence basis\"}")).andExpect(status().isOk());runDue();
        assertThat(jdbc.queryForObject("SELECT reason FROM governance_outcomes WHERE owner_type='ACCOUNT_ASSOCIATION_APPEAL' AND owner_id=?",String.class,appeal)).contains("Distinct preserved evidence basis");
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE business_type='ACCOUNT_ASSOCIATION_APPEAL' AND business_id=? AND notification_type='ASSOCIATION_APPEAL_DECIDED' AND delivery_status='SENT'",appeal)).isEqualTo(2);
        assertThat(associations.appealDetail(actor(buyer),appeal).get("outcomes")).asList().hasSize(1);
    }
    @Test void unsupportedPunishmentTypesAreRejectedWithoutCreatingFalseEffects() throws Exception {
        long d=violation();assertThatThrownBy(()->punishments.propose(admin(outsider),buyer,d,"CONTENT_REMOVAL","LISTING","Unsupported action",now(),now().plusHours(2))).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM punishments WHERE user_id=?",buyer)).isZero();
    }
    @Test void missingReviewKindIsNotFoundRatherThanAnInternalInvariantFailure() throws Exception {
        mvc.perform(get("/api/reexaminations/"+ids.nextId()+"/kind").header("Authorization",token(buyer))).andExpect(status().isNotFound());
    }

    @Test void exchangeSnapshotsCarryBothIntentsIntoImmutableReservationLegs() throws Exception {
        prepareOffer();jdbc.update("UPDATE products SET intent_type='EXCHANGE',exchange_terms='Reading lamp' WHERE id=?",product);
        jdbc.update("UPDATE products SET intent_type='GIFT',price=0 WHERE id=?",extraProduct);
        long proposal=exchanges.create(actor(buyer),extraProduct,product,"Structured exchange",UUID.randomUUID().toString());reservation=exchanges.accept(actor(seller),proposal);
        assertThat(jdbc.queryForObject("SELECT intent_type FROM exchange_snapshots WHERE proposal_id=? AND side='TARGET'",String.class,proposal)).isEqualTo("EXCHANGE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservation_snapshots WHERE reservation_id IN (SELECT first_reservation_id FROM exchange_proposals WHERE id=? UNION SELECT second_reservation_id FROM exchange_proposals WHERE id=?) AND intent_type IN ('GIFT','EXCHANGE')",Long.class,proposal,proposal)).isEqualTo(2);
        jdbc.update("UPDATE products SET intent_type='SALE',exchange_terms=NULL WHERE id=?",product);
        assertThat(jdbc.queryForObject("SELECT exchange_terms FROM reservation_snapshots WHERE product_id=?",String.class,product)).isEqualTo("Reading lamp");
    }
    @Test void exchangeOnlyItemRejectsSingleProductReservationWithoutOccupyingGoods() throws Exception {
        prepareOffer();jdbc.update("UPDATE products SET intent_type='EXCHANGE',exchange_terms='Another lamp' WHERE id=?",product);
        assertThatThrownBy(()->reservationService.create(actor(outsider),product,"Wrong flow")).isInstanceOf(ApiException.class);
        assertThat(count("SELECT COUNT(*) FROM reservations WHERE product_id=?",product)).isZero();
    }
    @Test void ordinaryGiftSnapshotRetainsTheIntentAtBookingTime() throws Exception {
        prepareOffer();jdbc.update("UPDATE products SET intent_type='GIFT',price=0 WHERE id=?",product);
        reservation=reservationService.create(actor(buyer),product,"Gift reservation").summary().id();
        jdbc.update("UPDATE products SET intent_type='SALE',price=20 WHERE id=?",product);
        var snapshot=reservationService.detail(actor(buyer),reservation).snapshot();assertThat(snapshot.intentType()).isEqualTo("GIFT");assertThat(snapshot.price()).isEqualByComparingTo("0");
    }
}
