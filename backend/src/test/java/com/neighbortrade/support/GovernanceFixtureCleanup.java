package com.neighbortrade.support;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;

/** Removes only cases reached from a specific test reservation, never a shared table reset. */
public final class GovernanceFixtureCleanup {
    private GovernanceFixtureCleanup() { }
    private static void guard(JdbcTemplate db) {
        if(!"neighbortrade_backend_test".equals(db.queryForObject("SELECT DATABASE()",String.class)))throw new IllegalStateException("Test cleanup refused outside the isolated test schema");
    }
    public static void casesForReservation(JdbcTemplate db,long reservation) {
        guard(db);
        for(long caseId:db.queryForList("SELECT id FROM dispute_cases WHERE reservation_id=?",Long.class,reservation)) {
            var decisions=db.queryForList("SELECT id FROM case_decisions WHERE dispute_case_id=?",Long.class,caseId);
            var appeals=select(db,"SELECT id FROM appeals WHERE case_decision_id IN ",decisions);
            var reviews=select(db,"SELECT id FROM reexaminations WHERE appeal_id IN ",appeals);
            var evidence=db.queryForList("SELECT id FROM evidences WHERE dispute_case_id=?",Long.class,caseId);
            var penalties=select(db,"SELECT id FROM punishments WHERE source_decision_id IN ",decisions);
            Map<String,List<Long>> owners=new LinkedHashMap<>();owners.put("DISPUTE_CASE",List.of(caseId));owners.put("CASE_DECISION",decisions);owners.put("APPEAL",appeals);owners.put("REEXAMINATION",reviews);owners.put("PUNISHMENT",penalties);owners.put("EVIDENCE",evidence);
            List<Long> notices=new ArrayList<>();
            for(var owner:owners.entrySet())for(long id:owner.getValue()) {
                var windows=db.queryForList("SELECT id FROM governance_windows WHERE owner_type=? AND owner_id=?",Long.class,owner.getKey(),id);
                delete(db,"governance_window_events","window_id",windows);delete(db,"governance_windows","id",windows);
                notices.addAll(db.queryForList("SELECT id FROM notifications WHERE business_type=? AND business_id=?",Long.class,owner.getKey(),id));
                db.update("DELETE FROM audit_logs WHERE business_type=? AND business_id=?",owner.getKey(),id);
                if(Set.of("APPEAL","REEXAMINATION").contains(owner.getKey()))db.update("DELETE FROM governance_outcomes WHERE owner_type=? AND owner_id=?",owner.getKey(),id);
            }
            delete(db,"punishment_action_logs","punishment_id",penalties);delete(db,"punishment_suspension_requests","punishment_id",penalties);delete(db,"punishment_approvals","punishment_id",penalties);delete(db,"punishments","id",penalties);
            delete(db,"evidence_links","evidence_id",evidence);delete(db,"reexaminations","id",reviews);delete(db,"appeals","id",appeals);delete(db,"case_decisions","id",decisions);
            db.update("DELETE FROM evidences WHERE dispute_case_id=?",caseId);db.update("DELETE FROM case_statements WHERE dispute_case_id=?",caseId);db.update("DELETE FROM case_contact_records WHERE dispute_case_id=?",caseId);db.update("DELETE FROM reservation_resolutions WHERE dispute_case_id=?",caseId);db.update("DELETE FROM cancellation_case_links WHERE dispute_case_id=?",caseId);db.update("DELETE FROM dispute_cases WHERE id=?",caseId);
            for(long notice:notices) { db.update("DELETE FROM scheduled_tasks WHERE business_type='NOTIFICATION' AND business_id=?",notice);db.update("DELETE FROM notification_delivery_attempts WHERE notification_id=?",notice);db.update("DELETE FROM audit_logs WHERE business_type='NOTIFICATION' AND business_id=?",notice);db.update("DELETE FROM notifications WHERE id=?",notice); }
        }
    }
    public static void associationsForUsers(JdbcTemplate db,List<Long> users) {
        guard(db);for(long user:users)for(long caseId:db.queryForList("SELECT id FROM account_association_cases WHERE suspected_user_id=?",Long.class,user)) {
            var appeals=db.queryForList("SELECT id FROM account_association_appeals WHERE association_case_id=?",Long.class,caseId);
            var reviews=select(db,"SELECT id FROM account_association_reexaminations WHERE appeal_id IN ",appeals);
            var evidence=db.queryForList("SELECT id FROM evidences WHERE account_association_case_id=?",Long.class,caseId);
            var penalties=db.queryForList("SELECT id FROM punishments WHERE user_id=? AND scope_detail=?",Long.class,user,"ASSOCIATION:"+caseId);
            Map<String,List<Long>> owners=new LinkedHashMap<>();owners.put("ACCOUNT_ASSOCIATION_CASE",List.of(caseId));owners.put("ACCOUNT_ASSOCIATION_APPEAL",appeals);owners.put("ACCOUNT_ASSOCIATION_REEXAMINATION",reviews);owners.put("REEXAMINATION",reviews);owners.put("PUNISHMENT",penalties);owners.put("EVIDENCE",evidence);
            List<Long> notices=new ArrayList<>();for(var owner:owners.entrySet())for(long id:owner.getValue()) {
                var windows=db.queryForList("SELECT id FROM governance_windows WHERE owner_type=? AND owner_id=?",Long.class,owner.getKey(),id);delete(db,"governance_window_events","window_id",windows);delete(db,"governance_windows","id",windows);
                db.update("DELETE FROM governance_outcomes WHERE owner_type=? AND owner_id=?",owner.getKey(),id);db.update("DELETE FROM audit_logs WHERE business_type=? AND business_id=?",owner.getKey(),id);
                notices.addAll(db.queryForList("SELECT id FROM notifications WHERE business_type=? AND business_id=?",Long.class,owner.getKey(),id));
            }
            delete(db,"punishment_action_logs","punishment_id",penalties);delete(db,"punishment_suspension_requests","punishment_id",penalties);delete(db,"punishment_approvals","punishment_id",penalties);delete(db,"punishments","id",penalties);
            delete(db,"evidence_links","evidence_id",evidence);delete(db,"evidences","id",evidence);delete(db,"account_association_reexaminations","id",reviews);delete(db,"account_association_appeals","id",appeals);db.update("DELETE FROM account_association_cases WHERE id=?",caseId);
            for(long notice:notices) {db.update("DELETE FROM scheduled_tasks WHERE business_type='NOTIFICATION' AND business_id=?",notice);db.update("DELETE FROM notification_delivery_attempts WHERE notification_id=?",notice);db.update("DELETE FROM audit_logs WHERE business_type='NOTIFICATION' AND business_id=?",notice);db.update("DELETE FROM notifications WHERE id=?",notice);}
        }
    }
    private static List<Long> select(JdbcTemplate db,String sql,List<Long> ids) {
        if(ids.isEmpty())return List.of();return db.queryForList(sql+placeholders(ids),Long.class,ids.toArray());
    }
    private static void delete(JdbcTemplate db,String table,String column,List<Long> ids) { if(!ids.isEmpty())db.update("DELETE FROM "+table+" WHERE "+column+" IN "+placeholders(ids),ids.toArray()); }
    private static String placeholders(List<Long> ids) { return "("+String.join(",",Collections.nCopies(ids.size(),"?"))+")"; }
}
