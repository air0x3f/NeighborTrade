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
public class PunishmentService {
    final GovernanceCaseService cases;
    public PunishmentService(GovernanceCaseService cases) { this.cases=cases; }
    public List<Map<String,Object>> list(AuthenticatedUser actor) {
        return isAdmin(actor)?cases.store().rows("SELECT * FROM punishments ORDER BY id DESC LIMIT 100"):
            cases.store().rows("SELECT * FROM punishments WHERE user_id=? ORDER BY id DESC LIMIT 100",actor.id());
    }
    public Map<String,Object> detail(AuthenticatedUser actor,long id) {
        var row=cases.store().one("SELECT * FROM punishments WHERE id=?",id);
        if(!isAdmin(actor) && actor.id()!=id(row,"user_id"))throw new ApiException(ErrorCode.FORBIDDEN);
        var result=new LinkedHashMap<>(row);
        result.put("actions",cases.store().rows("SELECT * FROM punishment_action_logs WHERE punishment_id=? ORDER BY id",id));
        result.put("approvals",cases.store().rows("SELECT * FROM punishment_approvals WHERE punishment_id=? ORDER BY id",id));
        result.put("suspensions",cases.store().rows("SELECT * FROM punishment_suspension_requests WHERE punishment_id=? ORDER BY id",id));return result;
    }
    @Transactional
    public long propose(AuthenticatedUser actor,long user,long decision,String type,String scope,String reason,LocalDateTime start,LocalDateTime end) {
        admin(actor);var decisionRow=cases.lockOwner("CASE_DECISION",decision);
        cases.requireCurrentDecision(decisionRow);
        var dispute=cases.store().one("SELECT * FROM dispute_cases WHERE id=?",id(decisionRow,"dispute_case_id"));
        independent(actor,cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id")));
        if(id(decisionRow,"subject_user_id")!=user || !"VIOLATION".equals(decisionRow.get("responsibility_result")))throw conflict("A final violation decision for this user is required");
        return insert(actor,user,decision,type,scope,reason,start,end,null);
    }
    long insert(AuthenticatedUser actor,long user,Long decision,String type,String scope,String reason,LocalDateTime start,LocalDateTime end,String scopeDetail) {
        if(actor.id()==user || !Set.of("FEATURE_RESTRICTION","TEMPORARY_SUSPENSION","PERMANENT_BAN").contains(type)
            || !Set.of("ACCOUNT","LOGIN","LISTING","TRADING","COMMUNICATION","ALL").contains(scope))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        boolean permanent="PERMANENT_BAN".equals(type);
        if(start==null || (permanent && end!=null) || (!permanent && (end==null || !end.isAfter(start) || !end.isAfter(cases.store().now()))))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        long id=cases.generator().nextId();String status=permanent?"PENDING_APPROVAL":"ACTIVE";
        cases.store().change("INSERT INTO punishments(id,user_id,punishment_type,reason,scope_code,scope_detail,is_permanent,status,start_at,end_at,source_decision_id,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
            id,user,type,text(reason,1000),scope,scopeDetail,permanent,status,start,end,decision,actor.id());
        if(permanent)cases.store().change("INSERT INTO punishment_approvals(id,punishment_id,proposed_by,proposal_basis) VALUES (?,?,?,?)",cases.generator().nextId(),id,actor.id(),reason);
        log(actor,id,null,"PROPOSED",null,status,reason);
        if(!permanent){ log(actor,id,null,"ACTIVATED",status,status,reason);cases.notice("PUNISHMENT",id,user,"PUNISHMENT_ACTIVE","平台已记录临时功能限制，请查看理由、范围、起止时间及申诉入口。受限期间仍可访问通知和本人历史。"); }
        return id;
    }
    @Transactional
    public void approve(AuthenticatedUser actor,long id,boolean approve,String reason) {
        admin(actor);var penalty=lock(id);
        if(!"PENDING_APPROVAL".equals(penalty.get("status")) || id(penalty,"created_by")==actor.id())throw conflict("A different second administrator must review a pending permanent restriction");
        if(id(penalty,"user_id")==actor.id())throw new ApiException(ErrorCode.FORBIDDEN);
        if(penalty.get("source_decision_id")!=null) {
            var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(penalty,"source_decision_id"));
            cases.requireCurrentDecision(decision);
            var dispute=cases.store().one("SELECT * FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));
            independent(actor,cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id")));
            if(approve && !"VIOLATION".equals(decision.get("responsibility_result")))throw conflict("An effective violation decision is required");
        }
        var approval=cases.store().one("SELECT * FROM punishment_approvals WHERE punishment_id=? FOR UPDATE",id);
        cases.store().change("UPDATE punishment_approvals SET review_decision=?,reviewed_by=?,reviewed_at=UTC_TIMESTAMP(3),review_basis=? WHERE id=?",approve?"APPROVED":"REJECTED",actor.id(),text(reason,1000),id(approval,"id"));
        cases.store().change("UPDATE punishments SET status=? WHERE id=?",approve?"ACTIVE":"REJECTED",id);
        log(actor,id,null,approve?"APPROVED":"REJECTED","PENDING_APPROVAL",approve?"ACTIVE":"REJECTED",reason);
        if(approve)cases.notice("PUNISHMENT",id,id(penalty,"user_id"),"PUNISHMENT_ACTIVE","永久限制已由两名不同管理员审核。请查看理由与申诉入口；永久限制不会自动到期。");
    }
    @Transactional
    public long requestPause(AuthenticatedUser actor,long id,String scope,String reason) {
        admin(actor);var penalty=lock(id);
        // Never lift an account-wide/high-risk ban via a narrow feature exception.
        if(!"ACTIVE".equals(penalty.get("status")) || !Set.of("LISTING","TRADING","COMMUNICATION").contains(scope) || !scope.equals(penalty.get("scope_code")))throw conflict("Only the exact feature scope can be paused; account-wide protections remain in force");
        long request=cases.generator().nextId();
        cases.store().change("INSERT INTO punishment_suspension_requests(id,punishment_id,punishment_decider_id,requested_by,request_reason,scope_codes) VALUES (?,?,?,?,?,JSON_ARRAY(?))",request,id,id(penalty,"created_by"),actor.id(),text(reason,10000),scope);
        log(actor,id,request,"SUSPENSION_REQUESTED","ACTIVE","ACTIVE",reason);return request;
    }
    @Transactional
    public void reviewPause(AuthenticatedUser actor,long request,boolean approve,String reason,int hours) {
        admin(actor);var head=cases.store().one("SELECT * FROM punishment_suspension_requests WHERE id=?",request);var penalty=lock(id(head,"punishment_id"));
        var pause=cases.store().one("SELECT * FROM punishment_suspension_requests WHERE id=? FOR UPDATE",request);
        if(!"PENDING".equals(pause.get("status")) || actor.id()==id(pause,"requested_by") || actor.id()==id(pause,"punishment_decider_id") || actor.id()==id(penalty,"user_id"))throw conflict("Pause approval requires an independent administrator");
        if(approve && (hours<1 || hours>48 || !"ACTIVE".equals(penalty.get("status"))))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        var now=cases.store().now();LocalDateTime end=now.plusHours(hours);
        if(time(penalty,"end_at")!=null && end.isAfter(time(penalty,"end_at")))end=time(penalty,"end_at");
        if(approve && !end.isAfter(now))throw conflict("Punishment has already expired");
        cases.store().change("UPDATE punishment_suspension_requests SET status=?,reviewed_by=?,reviewed_at=?,review_reason=?,approved_start_at=?,approved_end_at=?,actual_started_at=? WHERE id=?",
            approve?"ACTIVE":"REJECTED",actor.id(),now,text(reason,1000),approve?now:null,approve?end:null,approve?now:null,request);
        log(actor,id(penalty,"id"),request,approve?"SUSPENSION_APPROVED":"SUSPENSION_REJECTED","ACTIVE","ACTIVE",reason);
        if(approve)log(actor,id(penalty,"id"),request,"SUSPENSION_STARTED","ACTIVE","ACTIVE",reason);
    }
    @Transactional
    public void revoke(AuthenticatedUser actor,long id,String reason) {
        admin(actor);var penalty=lock(id);
        if("REVOKED".equals(penalty.get("status")))return;
        cases.store().change("UPDATE punishments SET status='REVOKED' WHERE id=?",id);
        log(actor,id,null,"REVOKED",penalty.get("status").toString(),"REVOKED",reason);
        cases.notice("PUNISHMENT",id,id(penalty,"user_id"),"PUNISHMENT_REVOKED","该项处罚已撤销，其他独立限制仍按各自决定执行。");
    }
    public Map<String,Object> lock(long id) {
        var head=cases.store().one("SELECT * FROM punishments WHERE id=?",id);
        if(head.get("source_decision_id")!=null)cases.lockOwner("CASE_DECISION",id(head,"source_decision_id"));
        return cases.store().one("SELECT * FROM punishments WHERE id=? FOR UPDATE",id);
    }
    void log(AuthenticatedUser actor,long id,Long pause,String action,String before,String after,String reason) {
        cases.store().change("INSERT INTO punishment_action_logs(id,punishment_id,suspension_request_id,action_type,actor_type,actor_id,reason,previous_status,new_status) VALUES (?,?,?,?,?,?,?,?,?)",
            cases.generator().nextId(),id,pause,action,actor==null?"SYSTEM":"ADMIN",actor==null?null:actor.id(),abbreviate(reason,1000),before,after);
        cases.audit(actor,"PUNISHMENT_"+action,"PUNISHMENT",id,"status="+after+"; suspensionId="+pause);
    }
    @Transactional
    public void expireDue() {
        for(var head:cases.store().rows("SELECT id FROM punishments WHERE status='ACTIVE' AND is_permanent=0 AND end_at<=UTC_TIMESTAMP(3) ORDER BY id LIMIT 50")) {
            var penalty=lock(id(head,"id"));
            if("ACTIVE".equals(penalty.get("status")) && !cases.store().now().isBefore(time(penalty,"end_at"))) {
                cases.store().change("UPDATE punishments SET status='EXPIRED' WHERE id=?",id(penalty,"id"));
                log(null,id(penalty,"id"),null,"EXPIRED","ACTIVE","EXPIRED","Temporary punishment reached its end time");
            }
        }
        for(var head:cases.store().rows("SELECT id,punishment_id FROM punishment_suspension_requests WHERE status='ACTIVE' AND approved_end_at<=UTC_TIMESTAMP(3) ORDER BY punishment_id,id LIMIT 50")) {
            lock(id(head,"punishment_id"));var pause=cases.store().one("SELECT * FROM punishment_suspension_requests WHERE id=? FOR UPDATE",id(head,"id"));
            if("ACTIVE".equals(pause.get("status"))) {
                cases.store().change("UPDATE punishment_suspension_requests SET status='EXPIRED',actual_ended_at=UTC_TIMESTAMP(3),end_reason='Approved pause expired' WHERE id=?",id(pause,"id"));
                log(null,id(pause,"punishment_id"),id(pause,"id"),"SUSPENSION_EXPIRED","ACTIVE","ACTIVE","Approved pause expired; remaining original restrictions apply");
            }
        }
    }
}
