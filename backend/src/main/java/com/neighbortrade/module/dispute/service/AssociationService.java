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
import static com.neighbortrade.module.dispute.service.EvidenceService.associationParty;

@Service
public class AssociationService {
    final GovernanceCaseService cases; final GovernanceWindowService windows; final PunishmentService punishments;
    public AssociationService(GovernanceCaseService cases,GovernanceWindowService windows,PunishmentService punishments) { this.cases=cases;this.windows=windows;this.punishments=punishments; }
    public List<Map<String,Object>> list(AuthenticatedUser actor) {
        return isAdmin(actor)?cases.store().rows("SELECT * FROM account_association_cases ORDER BY id DESC LIMIT 100"):
            cases.store().rows("SELECT * FROM account_association_cases WHERE primary_user_id=? OR suspected_user_id=? ORDER BY id DESC LIMIT 100",actor.id(),actor.id());
    }
    public Map<String,Object> detail(AuthenticatedUser actor,long id) {
        var row=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id);if(!isAdmin(actor))associationParty(actor,row);
        var result=new LinkedHashMap<>(row);
        result.put("evidences",cases.store().rows("SELECT id,submitter_id,original_filename,mime_type,description,status,submitted_at FROM evidences WHERE account_association_case_id=? ORDER BY id",id));
        result.put("windows",cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='ACCOUNT_ASSOCIATION_CASE' AND owner_id=? ORDER BY id",id));
        result.put("appeals",cases.store().rows("SELECT * FROM account_association_appeals WHERE association_case_id=? ORDER BY id",id));return result;
    }
    public Map<String,Object> appealDetail(AuthenticatedUser actor,long id) {
        var row=cases.store().one("SELECT * FROM account_association_appeals WHERE id=?",id);detail(actor,id(row,"association_case_id"));var result=new LinkedHashMap<>(row);
        result.put("windows",cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='ACCOUNT_ASSOCIATION_APPEAL' AND owner_id=? ORDER BY id",id));
        result.put("outcomes",cases.store().rows("SELECT * FROM governance_outcomes WHERE owner_type='ACCOUNT_ASSOCIATION_APPEAL' AND owner_id=?",id));
        result.put("reexaminations",cases.store().rows("SELECT * FROM account_association_reexaminations WHERE appeal_id=? ORDER BY reexamination_round",id));return result;
    }
    @Transactional
    public long open(AuthenticatedUser actor,long primary,long suspected,String signal,String reason,String evidenceSummary) {
        admin(actor);if(primary==suspected || actor.id()==primary || actor.id()==suspected || !Set.of("PHONE","EMAIL").contains(signal))throw new ApiException(ErrorCode.VALIDATION_ERROR,"Only phone/email evidence can initiate this human review; IP/device alone is insufficient");
        cases.store().rows("SELECT id FROM users WHERE id IN (?,?) ORDER BY id FOR UPDATE",primary,suspected);
        cases.store().one("SELECT id FROM users WHERE id=?",primary);cases.store().one("SELECT id FROM users WHERE id=?",suspected);
        if(cases.store().rows("SELECT id FROM punishments WHERE user_id=? AND is_permanent=1 AND status='ACTIVE' AND start_at<=UTC_TIMESTAMP(3)",primary).isEmpty())throw conflict("The primary account must have an active permanent restriction");
        if(!cases.store().rows("SELECT id FROM account_association_cases WHERE suspected_user_id=? AND status IN ('OPEN','INVESTIGATING')",suspected).isEmpty())throw conflict("An association review is already open");
        long id=cases.generator().nextId();var now=cases.store().now();
        cases.store().change("INSERT INTO account_association_cases(id,case_no,primary_user_id,suspected_user_id,status,allegation_reason,evidence_summary,opened_by) VALUES (?,?,?,?,'INVESTIGATING',?,?,?)",id,"AC"+id,primary,suspected,signal+": "+text(reason,9000),text(evidenceSummary,10000),actor.id());
        punishments.insert(actor,suspected,null,"FEATURE_RESTRICTION","TRADING","疑似规避限制，临时人工审查；未认定关联责任",now,now.plusHours(48),"ASSOCIATION:"+id);
        windows.open("ACCOUNT_ASSOCIATION_CASE",id,suspected,"ASSOCIATION_REVIEW",null,now,48,false);
        for(long user:List.of(primary,suspected))cases.notice("ACCOUNT_ASSOCIATION_CASE",id,user,"ASSOCIATION_EVIDENCE_REQUESTED","平台启动账号关联人工审查，请说明与提交材料。IP或设备相同不会直接认定关联，未回复也不等于承认。");
        cases.audit(actor,"ACCOUNT_ASSOCIATION_OPENED","ACCOUNT_ASSOCIATION_CASE",id,"signal="+signal+"; maximum initial review 48h");return id;
    }
    @Transactional
    public void extend(AuthenticatedUser actor,long id,int hours,String reason) {
        admin(actor);var row=cases.lockOwner("ACCOUNT_ASSOCIATION_CASE",id);independentAssociation(actor,row);
        if(hours<1 || hours>48 || !"INVESTIGATING".equals(row.get("status")))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var penalties=cases.store().rows("SELECT * FROM punishments WHERE user_id=? AND scope_detail=? ORDER BY id FOR UPDATE",id(row,"suspected_user_id"),"ASSOCIATION:"+id);
        var window=cases.store().one("SELECT * FROM governance_windows WHERE owner_type='ACCOUNT_ASSOCIATION_CASE' AND owner_id=? AND phase='ASSOCIATION_REVIEW' FOR UPDATE",id);
        var due=time(window,"deadline_at").plusHours(hours);if(due.isAfter(time(window,"started_at").plusHours(96)))throw conflict("Association review cannot exceed 96 hours");
        cases.extendWindow(actor,window,due,reason);
        for(var penalty:penalties)if("ACTIVE".equals(penalty.get("status")) && Boolean.FALSE.equals(penalty.get("is_permanent"))) {
            cases.store().change("UPDATE punishments SET end_at=? WHERE id=?",due,id(penalty,"id"));punishments.log(actor,id(penalty,"id"),null,"EXTENDED","ACTIVE","ACTIVE",reason);
        }
    }
    @Transactional
    public void decide(AuthenticatedUser actor,long id,boolean confirmed,String reason) {
        admin(actor);var row=cases.lockOwner("ACCOUNT_ASSOCIATION_CASE",id);independentAssociation(actor,row);
        if(!"INVESTIGATING".equals(row.get("status")))throw conflict("Association case already decided");
        for(long user:List.of(id(row,"primary_user_id"),id(row,"suspected_user_id"))) {
            var response=cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='ACCOUNT_ASSOCIATION_CASE' AND owner_id=? AND subject_user_id=? AND phase='EVIDENCE'",id,user);
            if(response.isEmpty())throw conflict("Both parties must receive their evidence notifications");
            if(cases.store().now().isBefore(time(response.get(0),"deadline_at")) && cases.store().rows("SELECT id FROM evidences WHERE account_association_case_id=? AND submitter_id=?",id,user).isEmpty())throw conflict("Each party must have a chance to explain");
        }
        if(confirmed && cases.store().rows("SELECT id FROM evidences WHERE account_association_case_id=? AND status='ACCEPTED'",id).isEmpty())throw conflict("A confirmed association requires accepted evidence; silence/IP/device alone is insufficient");
        cases.store().change("UPDATE account_association_cases SET status=?,decided_by=?,investigation_conclusion=? WHERE id=?",confirmed?"CONFIRMED":"DISMISSED",actor.id(),text(reason,10000),id);
        revokeLinked(actor,row,"初始人工审查已结束："+abbreviate(reason,800));
        if(confirmed)punishments.insert(actor,id(row,"suspected_user_id"),null,"PERMANENT_BAN","ALL",abbreviate(reason,1000),cases.store().now(),null,"ASSOCIATION:"+id);
        windows.complete("ACCOUNT_ASSOCIATION_CASE",id,"ASSOCIATION_REVIEW");
        cases.notice("ACCOUNT_ASSOCIATION_CASE",id,id(row,"suspected_user_id"),confirmed?"ASSOCIATION_DECIDED":"ASSOCIATION_DISMISSED","账号关联审查已结束。"+(confirmed?"请查看依据；7个自然日申诉期从本条通知成功送达起算，永久限制仍须独立双人审批。":"关联临时限制已解除，原账户的独立处罚不变。"));
        cases.audit(actor,"ACCOUNT_ASSOCIATION_DECIDED","ACCOUNT_ASSOCIATION_CASE",id,"confirmed="+confirmed);
    }
    @Transactional
    public long appeal(AuthenticatedUser actor,long id,String reason) {
        var row=cases.lockOwner("ACCOUNT_ASSOCIATION_CASE",id);
        if(actor.id()!=id(row,"suspected_user_id") || !"CONFIRMED".equals(row.get("status")))throw new ApiException(ErrorCode.FORBIDDEN);
        windows.requireOpen("ACCOUNT_ASSOCIATION_CASE",id,actor.id(),"APPEAL_WINDOW");long appeal=cases.generator().nextId();
        cases.store().change("INSERT INTO account_association_appeals(id,appeal_no,association_case_id,appellant_id,reason) VALUES (?,?,?,?,?)",appeal,"AA"+appeal,id,actor.id(),text(reason,10000));
        windows.open("ACCOUNT_ASSOCIATION_APPEAL",appeal,actor.id(),"APPEAL_REVIEW",null,cases.store().now(),5,true);windows.complete("ACCOUNT_ASSOCIATION_CASE",id,"APPEAL_WINDOW");return appeal;
    }
    @Transactional
    public void reviewAppeal(AuthenticatedUser actor,long id,String outcome,String reason) {
        admin(actor);var appeal=cases.lockOwner("ACCOUNT_ASSOCIATION_APPEAL",id);var row=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id(appeal,"association_case_id"));independentAssociation(actor,row);
        if(actor.id()==id(row,"decided_by") || !Set.of("SUBMITTED","UNDER_REVIEW").contains(appeal.get("status")))throw conflict("An independent reviewer is required for an unresolved appeal");
        outcome(actor,"ACCOUNT_ASSOCIATION_APPEAL",id,row,outcome,reason);
        cases.store().change("UPDATE account_association_appeals SET status=?,reviewed_by=?,reviewed_at=UTC_TIMESTAMP(3),review_note=? WHERE id=?","UPHOLD".equals(outcome)?"REJECTED":"ACCEPTED",actor.id(),text(reason,10000),id);
        windows.complete("ACCOUNT_ASSOCIATION_APPEAL",id,"APPEAL_REVIEW");
        for(long user:List.of(id(row,"primary_user_id"),id(row,"suspected_user_id")))cases.notice("ACCOUNT_ASSOCIATION_APPEAL",id,user,"ASSOCIATION_APPEAL_DECIDED","账号关联申诉结果："+outcome+"。只处理本案对新账号产生的限制，原账户处罚不变。");
    }
    @Transactional
    public long requestReexam(AuthenticatedUser actor,long appeal,String reason,String summary,LocalDateTime discovered,String discovery,List<Long> evidenceIds) {
        var parent=cases.lockOwner("ACCOUNT_ASSOCIATION_APPEAL",appeal);
        if(actor.id()!=id(parent,"appellant_id") || !Set.of("ACCEPTED","REJECTED").contains(parent.get("status")))throw new ApiException(ErrorCode.FORBIDDEN);
        var now=cases.store().now();if(discovered==null || discovered.isAfter(now) || discovered.isBefore(now.minusDays(30)) || evidenceIds==null || evidenceIds.isEmpty() || evidenceIds.size()>20)throw new ApiException(ErrorCode.VALIDATION_ERROR);
        long caseId=id(parent,"association_case_id");
        if(!cases.store().rows("SELECT id FROM account_association_reexaminations WHERE association_case_id=? AND status IN ('PENDING','IN_PROGRESS')",caseId).isEmpty())throw conflict("Resolve the active association review before starting another round");
        for(long evidence:evidenceIds) {
            var proof=cases.store().one("SELECT * FROM evidences WHERE id=?",evidence);
            if(proof.get("account_association_case_id")==null || id(proof,"account_association_case_id")!=caseId || id(proof,"submitter_id")!=actor.id() || time(proof,"submitted_at").isBefore(time(parent,"reviewed_at")) || !Set.of("SUBMITTED","ACCEPTED").contains(proof.get("status")))throw conflict("New evidence from this account-association case is required");
            if(!cases.store().rows("SELECT id FROM evidence_links WHERE evidence_id=? AND target_type='REEXAMINATION'",evidence).isEmpty())throw conflict("Evidence was used in an earlier review");
        }
        int round=((Number)cases.store().one("SELECT COALESCE(MAX(reexamination_round),0)+1 AS next FROM account_association_reexaminations WHERE appeal_id=?",appeal).get("next")).intValue();long id=cases.generator().nextId();
        cases.store().change("INSERT INTO account_association_reexaminations(id,appeal_id,association_case_id,reexamination_round,applicant_id,application_reason,new_evidence_summary,evidence_discovered_at,discovery_explanation) VALUES (?,?,?,?,?,?,?,?,?)",id,appeal,caseId,round,actor.id(),text(reason,10000),text(summary,10000),discovered,text(discovery,2000));
        if(!"ACCOUNT_ASSOCIATION_REEXAMINATION".equals(cases.resolveOwner("REEXAMINATION",id)))throw conflict("Review ownership is ambiguous");
        for(long evidence:evidenceIds)cases.store().change("INSERT INTO evidence_links(id,evidence_id,target_type,target_id,linked_by) VALUES (?,?,'REEXAMINATION',?,?)",cases.generator().nextId(),evidence,id,actor.id());
        windows.open("ACCOUNT_ASSOCIATION_REEXAMINATION",id,actor.id(),"REEXAM_ACCEPT",null,now,5,true);return id;
    }
    @Transactional
    public void acceptReexam(AuthenticatedUser actor,long id,boolean accept,String reason) {
        admin(actor);var review=cases.lockOwner("ACCOUNT_ASSOCIATION_REEXAMINATION",id);var row=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id(review,"association_case_id"));independentAssociation(actor,row);
        if(actor.id()==id(row,"decided_by") || !"PENDING".equals(review.get("status")))throw conflict("An independent reviewer is required for a pending application");
        cases.store().change("UPDATE account_association_reexaminations SET status=?,reviewer_id=?,review_basis=?,started_at=?,completed_at=?,result_summary=? WHERE id=?",accept?"IN_PROGRESS":"REJECTED",actor.id(),text(reason,10000),accept?cases.store().now():null,accept?null:cases.store().now(),accept?null:reason,id);
        windows.complete("ACCOUNT_ASSOCIATION_REEXAMINATION",id,"REEXAM_ACCEPT");
        if(accept) {
            windows.open("ACCOUNT_ASSOCIATION_REEXAMINATION",id,id(review,"applicant_id"),"REEXAM_REVIEW",null,cases.store().now(),5,true);
            cases.notice("ACCOUNT_ASSOCIATION_REEXAMINATION",id,id(row,"primary_user_id"),"REEXAM_COUNTERPARTY_REPLY","账号关联新证据复审已受理，请在通知成功送达后48小时内回应。");
        }
    }
    @Transactional
    public void advanceResponses(long id) {
        var row=cases.lockOwner("ACCOUNT_ASSOCIATION_REEXAMINATION",id);if(!"IN_PROGRESS".equals(row.get("status")))return;
        var response=cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='ACCOUNT_ASSOCIATION_REEXAMINATION' AND owner_id=? AND phase='COUNTERPARTY_REPLY'",id);
        if(response.isEmpty() || ("PENDING".equals(response.get(0).get("status")) && cases.store().now().isBefore(time(response.get(0),"deadline_at"))))return;
        cases.notice("ACCOUNT_ASSOCIATION_REEXAMINATION",id,id(row,"applicant_id"),"REEXAM_APPLICANT_REPLY","对方回应阶段已结束，请在通知成功送达后24小时内补充回应。");
    }
    @Transactional
    public void resolveReexam(AuthenticatedUser actor,long id,String result,String reason) {
        admin(actor);var review=cases.lockOwner("ACCOUNT_ASSOCIATION_REEXAMINATION",id);var row=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id(review,"association_case_id"));independentAssociation(actor,row);
        if(!"IN_PROGRESS".equals(review.get("status")) || actor.id()!=id(review,"reviewer_id"))throw conflict("Only the assigned reviewer may decide this review");
        for(String phase:List.of("COUNTERPARTY_REPLY","APPLICANT_REPLY")) {
            var reply=cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='ACCOUNT_ASSOCIATION_REEXAMINATION' AND owner_id=? AND phase=?",id,phase);
            if(reply.isEmpty() || ("PENDING".equals(reply.get(0).get("status")) && cases.store().now().isBefore(time(reply.get(0),"deadline_at"))))throw conflict("Both response windows must finish");
        }
        outcome(actor,"ACCOUNT_ASSOCIATION_REEXAMINATION",id,row,result,reason);
        cases.store().change("UPDATE account_association_reexaminations SET status='COMPLETED',review_result=?,review_basis=?,result_summary=?,completed_at=UTC_TIMESTAMP(3) WHERE id=?","UPHOLD".equals(result)?"UPHOLD":"REVOKE".equals(result)?"OVERTURN":"PARTIAL_OVERTURN",text(reason,10000),reason,id);
        windows.complete("ACCOUNT_ASSOCIATION_REEXAMINATION",id,"REEXAM_REVIEW");
        for(long user:List.of(id(row,"primary_user_id"),id(row,"suspected_user_id")))cases.notice("ACCOUNT_ASSOCIATION_REEXAMINATION",id,user,"REEXAMINATION_DECIDED","账号关联新证据复审已结束，结果："+result+"。请查看完整理由；原账号处罚继续独立处理。");
    }
    public Map<String,Object> reexamDetail(AuthenticatedUser actor,long id) {
        var row=cases.store().one("SELECT * FROM account_association_reexaminations WHERE id=?",id);detail(actor,id(row,"association_case_id"));var result=new LinkedHashMap<>(row);
        result.put("windows",cases.store().rows("SELECT * FROM governance_windows WHERE owner_type='ACCOUNT_ASSOCIATION_REEXAMINATION' AND owner_id=? ORDER BY id",id));
        result.put("outcomes",cases.store().rows("SELECT * FROM governance_outcomes WHERE owner_type='ACCOUNT_ASSOCIATION_REEXAMINATION' AND owner_id=? ORDER BY id",id));
        result.put("evidenceIds",cases.store().rows("SELECT evidence_id FROM evidence_links WHERE target_type='REEXAMINATION' AND target_id=? ORDER BY id",id));return result;
    }
    private void outcome(AuthenticatedUser actor,String type,long id,Map<String,Object> row,String result,String reason) {
        if(!Set.of("UPHOLD","MODIFY","REVOKE").contains(result))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        if(!"UPHOLD".equals(result)) {
            revokeLinked(actor,row,"关联申诉/复审成功："+abbreviate(reason,800));
            cases.store().change("UPDATE account_association_cases SET status='DISMISSED' WHERE id=?",id(row,"id"));
        }
        cases.store().change("INSERT INTO governance_outcomes(id,owner_type,owner_id,outcome,reason,decided_by) VALUES (?,?,?,?,?,?)",cases.generator().nextId(),type,id,result,text(reason,10000),actor.id());
        cases.audit(actor,"ASSOCIATION_REVIEW_DECIDED",type,id,"outcome="+result+"; original account penalties unchanged");
    }
    private void revokeLinked(AuthenticatedUser actor,Map<String,Object> row,String reason) {
        for(var penalty:cases.store().rows("SELECT id FROM punishments WHERE user_id=? AND scope_detail=? AND status NOT IN ('REVOKED','REJECTED','EXPIRED') ORDER BY id",id(row,"suspected_user_id"),"ASSOCIATION:"+id(row,"id")))punishments.revoke(actor,id(penalty,"id"),reason);
    }
    static void independentAssociation(AuthenticatedUser actor,Map<String,Object> row) { if(actor.id()==id(row,"primary_user_id") || actor.id()==id(row,"suspected_user_id"))throw new ApiException(ErrorCode.FORBIDDEN); }
}
