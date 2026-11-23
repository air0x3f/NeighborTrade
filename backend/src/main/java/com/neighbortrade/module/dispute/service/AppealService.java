package com.neighbortrade.module.dispute.service;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static com.neighbortrade.module.dispute.repository.GovernanceRepository.*;
import static com.neighbortrade.module.dispute.service.GovernanceCaseService.*;

@Service
public class AppealService {
    final GovernanceCaseService cases; final GovernanceWindowService windows; final PunishmentService punishments;
    public AppealService(GovernanceCaseService cases,GovernanceWindowService windows,PunishmentService punishments) { this.cases=cases;this.windows=windows;this.punishments=punishments; }
    public List<Map<String,Object>> list(AuthenticatedUser actor) {
        return isAdmin(actor)?cases.store().rows("SELECT * FROM appeals ORDER BY id DESC LIMIT 100"):
            cases.store().rows("SELECT * FROM appeals WHERE appellant_id=? ORDER BY id DESC LIMIT 100",actor.id());
    }
    public Map<String,Object> detail(AuthenticatedUser actor,long appeal) {
        var row=cases.store().one("SELECT * FROM appeals WHERE id=?",appeal);
        var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(row,"case_decision_id"));
        cases.detail(actor,id(decision,"dispute_case_id"));
        var result=new LinkedHashMap<>(row);
        result.put("dispute_case_id",id(cases.store().one("SELECT dispute_case_id FROM case_decisions WHERE id=?",id(row,"case_decision_id")),"dispute_case_id"));
        result.put("outcomes",cases.store().rows("SELECT * FROM governance_outcomes WHERE owner_type='APPEAL' AND owner_id=?",appeal));
        result.put("windows",cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='APPEAL' AND owner_id=?",appeal));
        result.put("reexaminations",cases.store().rows("SELECT * FROM reexaminations WHERE appeal_id=? ORDER BY reexamination_round",appeal));return result;
    }
    @Transactional
    public long submit(AuthenticatedUser actor,long decision,String reason) {
        var row=cases.lockOwner("CASE_DECISION",decision);
        if(actor.id()!=id(row,"subject_user_id"))throw new ApiException(ErrorCode.FORBIDDEN);
        latest(row);windows.requireOpen("CASE_DECISION",decision,actor.id(),"APPEAL_WINDOW");
        long id=cases.generator().nextId();cases.store().change("INSERT INTO appeals(id,appeal_no,case_decision_id,appellant_id,reason) VALUES (?,?,?,?,?)",id,"A"+id,decision,actor.id(),text(reason,10000));
        windows.open("APPEAL",id,actor.id(),"APPEAL_REVIEW",null,cases.store().now(),5,true);
        windows.complete("CASE_DECISION",decision,"APPEAL_WINDOW");
        cases.store().change("UPDATE dispute_cases SET status='APPEALED' WHERE id=?",id(row,"dispute_case_id"));
        cases.audit(actor,"APPEAL_SUBMITTED","APPEAL",id,"decisionId="+decision);return id;
    }
    @Transactional
    public long review(AuthenticatedUser actor,long appeal,String outcome,String result,String reason,String basis) {
        admin(actor);var row=cases.lockOwner("APPEAL",appeal);var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(row,"case_decision_id"));
        independentReviewer(actor,decision);if(!Set.of("SUBMITTED","UNDER_REVIEW").contains(row.get("status")))throw conflict("Appeal already resolved");
        long next=recordOutcome(actor,"APPEAL",appeal,decision,outcome,result,reason,basis);
        cases.store().change("UPDATE appeals SET status=?,reviewed_by=?,reviewed_at=UTC_TIMESTAMP(3),review_note=? WHERE id=?","UPHOLD".equals(outcome)?"REJECTED":"ACCEPTED",actor.id(),text(reason,10000),appeal);
        windows.complete("APPEAL",appeal,"APPEAL_REVIEW");notifyParties("APPEAL",appeal,decision,"APPEAL_DECIDED","申诉已处理，结果："+outcome+"。请查看处理理由和新证据复审入口。");return next;
    }
    @Transactional
    public long requestReexam(AuthenticatedUser actor,long appeal,String reason,String summary,LocalDateTime discovered,String discovery,List<Long> evidenceIds) {
        var parent=cases.lockOwner("APPEAL",appeal);
        if(actor.id()!=id(parent,"appellant_id"))throw new ApiException(ErrorCode.FORBIDDEN);
        if(!Set.of("ACCEPTED","REJECTED").contains(parent.get("status")))throw conflict("Appeal must first be decided");
        var original=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(parent,"case_decision_id"));
        original=cases.currentDecision(original);
        if(!cases.store().rows("SELECT r.id FROM reexaminations r JOIN case_decisions d ON d.id=r.original_decision_id WHERE d.dispute_case_id=? AND d.subject_user_id=? AND r.status IN ('PENDING','IN_PROGRESS')",id(original,"dispute_case_id"),actor.id()).isEmpty())throw conflict("Resolve the active review before starting another round");
        var now=cases.store().now();if(discovered==null || discovered.isAfter(now) || discovered.isBefore(now.minusDays(30)))throw conflict("New-evidence application must be within 30 days of discovery");
        if(evidenceIds==null || evidenceIds.isEmpty() || evidenceIds.size()>20 || new HashSet<>(evidenceIds).size()!=evidenceIds.size())throw new ApiException(ErrorCode.VALIDATION_ERROR);
        for(long evidence:evidenceIds) {
            var proof=cases.store().one("SELECT * FROM evidences WHERE id=?",evidence);
            if(proof.get("dispute_case_id")==null || id(proof,"dispute_case_id")!=id(original,"dispute_case_id") || id(proof,"submitter_id")!=actor.id()
                || time(proof,"submitted_at").isBefore(time(original,"decided_at")) || !Set.of("SUBMITTED","ACCEPTED").contains(proof.get("status")))throw conflict("Only previously unreviewed new evidence from this case may be used");
            if(!cases.store().rows("SELECT id FROM evidence_links WHERE evidence_id=? AND target_type='REEXAMINATION'",evidence).isEmpty())throw conflict("Evidence was already used in an earlier reexamination");
        }
        int round=((Number)cases.store().one("SELECT COALESCE(MAX(reexamination_round),0)+1 AS next FROM reexaminations WHERE appeal_id=?",appeal).get("next")).intValue();
        long id=cases.generator().nextId();cases.store().change("INSERT INTO reexaminations(id,appeal_id,original_decision_id,reexamination_round,applicant_id,application_reason,new_evidence_summary,evidence_discovered_at,discovery_explanation) VALUES (?,?,?,?,?,?,?,?,?)",id,appeal,id(original,"id"),round,actor.id(),text(reason,10000),text(summary,10000),discovered,text(discovery,2000));
        for(long evidence:evidenceIds)cases.store().change("INSERT INTO evidence_links(id,evidence_id,target_type,target_id,linked_by) VALUES (?,?,'REEXAMINATION',?,?)",cases.generator().nextId(),evidence,id,actor.id());
        windows.open("REEXAMINATION",id,actor.id(),"REEXAM_ACCEPT",null,now,5,true);
        cases.audit(actor,"REEXAMINATION_REQUESTED","REEXAMINATION",id,"appealId="+appeal+"; evidenceCount="+evidenceIds.size());return id;
    }
    public Map<String,Object> reexamDetail(AuthenticatedUser actor,long id) {
        var row=cases.store().one("SELECT * FROM reexaminations WHERE id=?",id);var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(row,"original_decision_id"));
        cases.detail(actor,id(decision,"dispute_case_id"));var result=new LinkedHashMap<>(row);result.put("dispute_case_id",id(decision,"dispute_case_id"));
        result.put("windows",cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='REEXAMINATION' AND owner_id=? ORDER BY id",id));
        result.put("outcomes",cases.store().rows("SELECT * FROM governance_outcomes WHERE owner_type='REEXAMINATION' AND owner_id=?",id));
        result.put("evidenceIds",cases.store().rows("SELECT evidence_id FROM evidence_links WHERE target_type='REEXAMINATION' AND target_id=? ORDER BY id",id));return result;
    }
    @Transactional
    public void acceptReexam(AuthenticatedUser actor,long id,boolean accept,String reason) {
        admin(actor);var row=cases.lockOwner("REEXAMINATION",id);var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(row,"original_decision_id"));
        independentReviewer(actor,decision);if(!"PENDING".equals(row.get("status")))throw conflict("Application was already processed");
        cases.store().change("UPDATE reexaminations SET status=?,reviewer_id=?,review_basis=?,started_at=?,completed_at=?,result_summary=? WHERE id=?",accept?"IN_PROGRESS":"REJECTED",actor.id(),text(reason,10000),accept?cases.store().now():null,accept?null:cases.store().now(),accept?null:reason,id);
        windows.complete("REEXAMINATION",id,"REEXAM_ACCEPT");
        if(accept) {
            windows.open("REEXAMINATION",id,id(row,"applicant_id"),"REEXAM_REVIEW",null,cases.store().now(),5,true);
            var dispute=cases.store().one("SELECT * FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));var reservation=cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id"));
            long other=parties(reservation).stream().filter(user->user!=id(row,"applicant_id")).findFirst().orElseThrow();
            cases.notice("REEXAMINATION",id,other,"REEXAM_COUNTERPARTY_REPLY","平台正在复审，请在本条通知成功送达后48小时内回应新证据。");
        }
        notifyParties("REEXAMINATION",id,decision,accept?"REEXAM_ACCEPTED":"REEXAM_REJECTED",accept?"新证据复审已受理，请关注回应期限与后续结果。":"新证据复审未受理，请查看受理审查理由。");
        cases.audit(actor,accept?"REEXAMINATION_ACCEPTED":"REEXAMINATION_REJECTED","REEXAMINATION",id,abbreviate(reason,800));
    }
    @Transactional
    public void advanceResponses(long id) {
        var row=cases.lockOwner("REEXAMINATION",id);if(!"IN_PROGRESS".equals(row.get("status")))return;
        var response=cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='REEXAMINATION' AND owner_id=? AND phase='COUNTERPARTY_REPLY'",id);
        if(response.isEmpty() || ("PENDING".equals(response.get(0).get("status")) && cases.store().now().isBefore(time(response.get(0),"deadline_at"))))return;
        cases.notice("REEXAMINATION",id,id(row,"applicant_id"),"REEXAM_APPLICANT_REPLY","对方回应阶段已结束，请在本条通知成功送达后24小时内提交补充回应。");
    }
    @Transactional
    public long reply(AuthenticatedUser actor,long id,String content) {
        var row=cases.lockOwner("REEXAMINATION",id);if(!"IN_PROGRESS".equals(row.get("status")))throw conflict("Review is not in progress");
        var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(row,"original_decision_id"));var dispute=cases.store().one("SELECT * FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));
        party(actor,cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id")));
        String phase=actor.id()==id(row,"applicant_id")?"APPLICANT_REPLY":"COUNTERPARTY_REPLY";
        windows.requireOpen("REEXAMINATION",id,actor.id(),phase);
        int version=((Number)cases.store().one("SELECT COALESCE(MAX(version_no),0)+1 AS next FROM case_statements WHERE dispute_case_id=? AND submitter_id=?",id(dispute,"id"),actor.id()).get("next")).intValue();
        long statement=cases.generator().nextId();cases.store().change("INSERT INTO case_statements(id,dispute_case_id,submitter_id,version_no,content) VALUES (?,?,?,?,?)",statement,id(dispute,"id"),actor.id(),version,"复审#"+id+" / "+phase+"："+text(content,9000));
        windows.complete("REEXAMINATION",id,phase);cases.audit(actor,"REEXAMINATION_REPLY","REEXAMINATION",id,"statementId="+statement+"; phase="+phase);return statement;
    }
    @Transactional
    public long resolveReexam(AuthenticatedUser actor,long id,String outcome,String result,String reason,String basis) {
        admin(actor);var row=cases.lockOwner("REEXAMINATION",id);var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(row,"original_decision_id"));independentReviewer(actor,decision);
        if(!"IN_PROGRESS".equals(row.get("status")) || id(row,"reviewer_id")!=actor.id())throw conflict("Only the assigned independent reviewer may conclude this review");
        for(String phase:List.of("COUNTERPARTY_REPLY","APPLICANT_REPLY")) {
            var response=cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='REEXAMINATION' AND owner_id=? AND phase=?",id,phase);
            if(response.isEmpty() || ("PENDING".equals(response.get(0).get("status")) && cases.store().now().isBefore(time(response.get(0),"deadline_at"))))throw conflict("Both independent response opportunities must finish");
        }
        long next=recordOutcome(actor,"REEXAMINATION",id,decision,outcome,result,reason,basis);
        cases.store().change("UPDATE reexaminations SET status='COMPLETED',review_result=?,review_basis=?,result_summary=?,result_decision_id=?,completed_at=UTC_TIMESTAMP(3) WHERE id=?","UPHOLD".equals(outcome)?"UPHOLD":"REVOKE".equals(outcome)?"OVERTURN":"PARTIAL_OVERTURN",text(basis,10000),text(reason,10000),next==0?null:next,id);
        windows.complete("REEXAMINATION",id,"REEXAM_REVIEW");notifyParties("REEXAMINATION",id,decision,"REEXAMINATION_DECIDED","新证据复审已结束，结果："+outcome+"；历史决定和材料继续保留。");return next;
    }
    long recordOutcome(AuthenticatedUser actor,String type,long owner,Map<String,Object> original,String outcome,String result,String reason,String basis) {
        if(!Set.of("UPHOLD","MODIFY","REVOKE").contains(outcome))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        latest(original);long next=0;
        if(!"UPHOLD".equals(outcome)) {
            String verdict="REVOKE".equals(outcome)?"NO_VIOLATION":result;
            if(!Set.of("NO_VIOLATION","VIOLATION","INSUFFICIENT_EVIDENCE").contains(verdict))throw new ApiException(ErrorCode.VALIDATION_ERROR);
            next=cases.appendDecision(actor,id(original,"dispute_case_id"),id(original,"subject_user_id"),original.get("subject_role").toString(),verdict,reason,basis);
            for(var penalty:cases.store().rows("SELECT id FROM punishments WHERE source_decision_id=? AND status NOT IN ('REVOKED','EXPIRED','REJECTED') ORDER BY id",id(original,"id")))
                punishments.revoke(actor,id(penalty,"id"),"责任决定经申诉/复审变更，原关联处罚撤销："+abbreviate(reason,800));
            cases.notice("CASE_DECISION",next,id(original,"subject_user_id"),"DECISION_FINAL","责任决定已变更，请查看新决定、信用与处罚记录；原记录继续保留。");
        }
        cases.store().change("INSERT INTO governance_outcomes(id,owner_type,owner_id,outcome,original_decision_id,result_decision_id,reason,decided_by) VALUES (?,?,?,?,?,?,?,?)",cases.generator().nextId(),type,owner,outcome,id(original,"id"),next==0?null:next,text(reason,10000),actor.id());
        cases.audit(actor,"GOVERNANCE_REVIEW_DECIDED",type,owner,"outcome="+outcome+"; old="+id(original,"id")+"; new="+next);return next;
    }
    void independentReviewer(AuthenticatedUser actor,Map<String,Object> decision) {
        var dispute=cases.store().one("SELECT * FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));independent(actor,cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id")));
        if(actor.id()==id(decision,"decided_by"))throw conflict("The original decision maker cannot review their own decision");
    }
    void latest(Map<String,Object> decision) {
        cases.requireCurrentDecision(decision);
    }
    void notifyParties(String type,long owner,Map<String,Object> decision,String event,String message) {
        var dispute=cases.store().one("SELECT * FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));
        var reservation=cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id"));
        for(long user:parties(reservation))cases.notice(type,owner,user,event,message);
    }
}
