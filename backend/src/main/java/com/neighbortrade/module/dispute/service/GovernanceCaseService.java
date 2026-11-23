package com.neighbortrade.module.dispute.service;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.common.contract.PlatformReviewCasePort;
import com.neighbortrade.module.dispute.repository.GovernanceRepository;
import com.neighbortrade.module.notification.service.NotificationOutboxService;
import com.neighbortrade.module.reservation.service.HandoverService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
import static com.neighbortrade.module.dispute.repository.GovernanceRepository.*;

@Service
public class GovernanceCaseService implements PlatformReviewCasePort {
    private final com.neighbortrade.common.contract.ReservationGroupPort groups;
    final GovernanceRepository db; final SnowflakeIdGenerator ids; final NotificationOutboxService outbox;
    private final HandoverService handovers;
    public GovernanceCaseService(GovernanceRepository db,SnowflakeIdGenerator ids,NotificationOutboxService outbox, com.neighbortrade.common.contract.ReservationGroupPort groups,HandoverService handovers) {
        this.groups=groups;
        this.db=db;this.ids=ids;this.outbox=outbox;this.handovers=handovers;
    }
    public GovernanceRepository store() { return db; }
    public SnowflakeIdGenerator generator() { return ids; }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void openForCancellation(Long requestId) {
        var request=db.one("SELECT * FROM cancellation_requests WHERE id=?",requestId);
        if(!db.rows("SELECT id FROM cancellation_case_links WHERE cancellation_request_id=?",requestId).isEmpty())return;
        long reservation=id(request,"reservation_id");
        var row=db.one("SELECT * FROM reservations WHERE id=?",reservation);
        long caseId=insertCase(row,id(request,"requested_by"),"取消申请超时平台审查",request.get("request_reason").toString());
        db.change("INSERT INTO cancellation_case_links(id,cancellation_request_id,dispute_case_id) VALUES (?,?,?)",ids.nextId(),requestId,caseId);
    }
    @Transactional
    public long open(AuthenticatedUser actor,long reservation,String title,String reason) {
        var row=lockReservation(reservation);party(actor,row);
        if(!Set.of("ACCEPTED","COMPLETED").contains(row.get("status")))throw conflict("Only accepted or completed trades can open a dispute");
        if(!db.rows("SELECT id FROM dispute_cases WHERE reservation_id=? AND status NOT IN ('CLOSED')",reservation).isEmpty())throw conflict("An existing case must be processed first");
        if("ACCEPTED".equals(row.get("status"))) { db.change("UPDATE reservations SET status='PLATFORM_REVIEW' WHERE id=?",reservation); groups.transitionPartner(reservation,"ACCEPTED","PLATFORM_REVIEW",null); }
        return insertCase(row,actor.id(),text(title,200),text(reason,10000));
    }
    private long insertCase(Map<String,Object> row,long actor,String title,String description) {
        long caseId=ids.nextId();
        db.change("INSERT INTO dispute_cases(id,case_no,reservation_id,opened_by,status,title,description) VALUES (?,?,?,?,'WAITING_EVIDENCE',?,?)",caseId,"C"+caseId,id(row,"id"),actor,title,description);
        for(long user:parties(row))notice("DISPUTE_CASE",caseId,user,"CASE_EVIDENCE_REQUESTED","平台已立案，请提交说明与证据；你的48小时期限从本条通知成功送达时起算。");
        audit(null,"CASE_OPENED","DISPUTE_CASE",caseId,"Evidence opportunities opened independently; no liability determined");
        return caseId;
    }
    public List<Map<String,Object>> list(AuthenticatedUser actor) {
        if(isAdmin(actor))return db.rows("SELECT * FROM dispute_cases ORDER BY id DESC LIMIT 100");
        return db.rows("SELECT c.* FROM dispute_cases c JOIN reservations r ON r.id=c.reservation_id WHERE r.buyer_id=? OR r.seller_id=? ORDER BY c.id DESC LIMIT 100",actor.id(),actor.id());
    }
    public Map<String,Object> detail(AuthenticatedUser actor,long caseId) {
        var row=db.one("SELECT * FROM dispute_cases WHERE id=?",caseId);var reservation=db.one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id"));read(actor,reservation);
        var result=new LinkedHashMap<>(row);
        if (isAdmin(actor)) {
            result.put("assignmentHistory", db.rows("SELECT id,actor_id,action_type,summary,created_at FROM audit_logs WHERE business_type='DISPUTE_CASE' AND business_id=? AND action_type IN ('CASE_CLAIMED','CASE_TRANSFERRED') ORDER BY created_at,id", caseId));
        } else {
            result.remove("assigned_auditor_id");
            result.remove("assignment_version");
        }
        result.put("parties",db.rows("SELECT u.id,u.display_name,CASE WHEN u.id=? THEN 'BUYER' ELSE 'SELLER' END AS party_role FROM users u WHERE u.id IN (?,?) ORDER BY u.id",id(reservation,"buyer_id"),id(reservation,"buyer_id"),id(reservation,"seller_id")));
        result.put("handoverEvents",handovers.events(actor,id(reservation,"id")));
        result.put("statements",db.rows("SELECT * FROM case_statements WHERE dispute_case_id=? ORDER BY id",caseId));
        result.put("evidences",db.rows("SELECT id,submitter_id,source_type,original_filename,mime_type,file_size_bytes,description,status,submitted_at FROM evidences WHERE dispute_case_id=? ORDER BY id",caseId));
        result.put("windows",db.rows("SELECT * FROM governance_windows WHERE (owner_type='DISPUTE_CASE' AND owner_id=?) OR (owner_type='CASE_DECISION' AND owner_id IN (SELECT id FROM case_decisions WHERE dispute_case_id=?)) ORDER BY id",caseId,caseId));
        result.put("resolutions",db.rows("SELECT * FROM reservation_resolutions WHERE dispute_case_id=? ORDER BY resolution_round",caseId));
        result.put("decisions",db.rows("SELECT * FROM case_decisions WHERE dispute_case_id=? ORDER BY decision_round,subject_role",caseId));
        result.put("notices",db.rows("SELECT id,business_type,business_id,recipient_id,notification_type,delivery_status,sent_at,created_at FROM notifications WHERE (business_type='DISPUTE_CASE' AND business_id=?) OR (business_type='CASE_DECISION' AND business_id IN (SELECT id FROM case_decisions WHERE dispute_case_id=?)) ORDER BY id",caseId,caseId));
        if(isAdmin(actor))result.put("tasks",db.rows("SELECT t.* FROM scheduled_tasks t JOIN notifications n ON t.business_type='NOTIFICATION' AND t.business_id=n.id WHERE (n.business_type='DISPUTE_CASE' AND n.business_id=?) OR (n.business_type='CASE_DECISION' AND n.business_id IN (SELECT id FROM case_decisions WHERE dispute_case_id=?)) ORDER BY t.id",caseId,caseId));
        if(isAdmin(actor))result.put("contacts",db.rows("SELECT * FROM case_contact_records WHERE dispute_case_id=? ORDER BY id",caseId));
        return result;
    }
    @Transactional
    public long statement(AuthenticatedUser actor,long caseId,String content) {
        var row=lockCase(caseId);var reservation=db.one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id"));party(actor,reservation);requireEvidenceWindow(caseId,actor.id());
        int version=((Number)db.one("SELECT COALESCE(MAX(version_no),0)+1 AS next FROM case_statements WHERE dispute_case_id=? AND submitter_id=?",caseId,actor.id()).get("next")).intValue();
        long id=ids.nextId();db.change("INSERT INTO case_statements(id,dispute_case_id,submitter_id,version_no,content) VALUES (?,?,?,?,?)",id,caseId,actor.id(),version,text(content,10000));
        audit(actor,"CASE_STATEMENT_SUBMITTED","DISPUTE_CASE",caseId,"statementId="+id+"; version="+version);return id;
    }
    public void requireEvidenceWindow(long caseId,long userId) {
        var windows=db.rows("SELECT * FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=? AND subject_user_id=? AND phase='EVIDENCE'",caseId,userId);
        if(windows.isEmpty())throw conflict("Your successful evidence notification is still pending");
        var window=windows.get(0);if(!"PENDING".equals(window.get("status")) || !db.now().isBefore(time(window,"deadline_at")))throw conflict("Evidence submission deadline has passed");
    }
    @Transactional
    public long contact(AuthenticatedUser actor,long caseId,long user,String method,String outcome,String note,LocalDateTime at) {
        return contact(actor,caseId,user,method,outcome,note,at,null);
    }
    @Transactional
    public long contact(AuthenticatedUser actor,long caseId,long user,String method,String outcome,String note,LocalDateTime at,Integer expected) {
        admin(actor);var row=lockCase(caseId);var reservation=db.one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id"));independent(actor,reservation);
        requireAssignedVersion(actor,row,expected);
        if(!parties(reservation).contains(user))throw new ApiException(ErrorCode.FORBIDDEN);
        if(at==null || at.isAfter(db.now()) || at.isBefore(time(row,"opened_at")))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        if(!Set.of("IN_APP","PHONE","EMAIL","OTHER").contains(method) || !Set.of("REACHED","NO_RESPONSE","UNREACHABLE").contains(outcome))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        long id=ids.nextId();db.change("INSERT INTO case_contact_records(id,dispute_case_id,party_user_id,contacted_by,method,outcome,note,contacted_at) VALUES (?,?,?,?,?,?,?,?)",id,caseId,user,actor.id(),method,outcome,text(note,2000),at);
        audit(actor,"CASE_CONTACT_RECORDED","DISPUTE_CASE",caseId,"contactId="+id+"; party="+user+"; outcome="+outcome);return id;
    }
    @Transactional
    public long resolveReservation(AuthenticatedUser actor,long caseId,String outcome,String reason) {
        return resolveReservation(actor,caseId,outcome,reason,null);
    }
    @Transactional
    public long resolveReservation(AuthenticatedUser actor,long caseId,String outcome,String reason,Integer expected) {
        admin(actor);var row=lockCase(caseId);var reservation=db.one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id"));independent(actor,reservation);
        requireAssignedVersion(actor,row,expected);
        if(!Set.of("MAINTAIN","TERMINATE","EXTEND").contains(outcome))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        if(!"EXTEND".equals(outcome))ensureFairOpportunity(caseId,reservation);
        if(!db.rows("SELECT id FROM reservation_resolutions WHERE dispute_case_id=? AND outcome IN ('MAINTAIN','TERMINATE')",caseId).isEmpty())throw conflict("Reservation disposition already recorded");
        if("EXTEND".equals(outcome)) {
            var windows=db.rows("SELECT * FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=? AND phase='EVIDENCE' ORDER BY id FOR UPDATE",caseId);
            if(windows.size()!=2)throw conflict("Both evidence notifications must first be delivered");
            for(var window:windows)extendWindow(actor,window,time(window,"deadline_at").plusHours(48),reason);
        } else {
            if(!"PLATFORM_REVIEW".equals(reservation.get("status")))throw conflict("Reservation is not awaiting platform disposition");
            String next="TERMINATE".equals(outcome)?"FORCE_TERMINATED":"ACCEPTED";
            db.change("UPDATE reservations SET status=?,closed_at=?,close_reason=? WHERE id=?",next,"TERMINATE".equals(outcome)?db.now():null,"TERMINATE".equals(outcome)?"Platform resolution; see case #"+caseId:null,id(reservation,"id"));
            groups.transitionPartner(id(reservation,"id"),"PLATFORM_REVIEW",next,reason);
            for(var link:db.rows("SELECT cancellation_request_id FROM cancellation_case_links WHERE dispute_case_id=?",caseId))
                db.change("UPDATE cancellation_requests SET status=?,responded_by=?,responded_at=UTC_TIMESTAMP(3),resolution_note=? WHERE id=? AND status='PENDING'","TERMINATE".equals(outcome)?"APPROVED":"REJECTED",actor.id(),"平台处理："+abbreviate(reason,900),id(link,"cancellation_request_id"));
        }
        long id=ids.nextId();int round=((Number)db.one("SELECT COALESCE(MAX(resolution_round),0)+1 AS next FROM reservation_resolutions WHERE dispute_case_id=?",caseId).get("next")).intValue();
        db.change("INSERT INTO reservation_resolutions(id,dispute_case_id,resolution_round,outcome,reason,decided_by) VALUES (?,?,?,?,?,?)",id,caseId,round,outcome,text(reason,10000),actor.id());
        for(long user:parties(reservation))notice("DISPUTE_CASE",caseId,user,"RESERVATION_PLATFORM_RESOLVED","平台已记录预约处理结果："+outcome+"。预约处理与责任认定相互独立，请查看案件详情。");
        audit(actor,"RESERVATION_PLATFORM_RESOLVED","DISPUTE_CASE",caseId,"resolutionId="+id+"; outcome="+outcome);return id;
    }
    @Transactional
    public long decide(AuthenticatedUser actor,long caseId,long subject,String result,String explanation,String basis) {
        return decide(actor,caseId,subject,result,explanation,basis,null);
    }
    @Transactional
    public long decide(AuthenticatedUser actor,long caseId,long subject,String result,String explanation,String basis,Integer expected) {
        admin(actor);var row=lockCase(caseId);var reservation=db.one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id"));independent(actor,reservation);
        requireAssignedVersion(actor,row,expected);
        ensureFairOpportunity(caseId,reservation);
        if(!parties(reservation).contains(subject) || !Set.of("NO_VIOLATION","VIOLATION","INSUFFICIENT_EVIDENCE").contains(result))throw new ApiException(ErrorCode.VALIDATION_ERROR);
        String role=subject==id(reservation,"buyer_id")?"BUYER":"SELLER";
        if(!db.rows("SELECT id FROM case_decisions WHERE dispute_case_id=? AND subject_user_id=? AND is_final=1",caseId,subject).isEmpty())throw conflict("Use appeal or reexamination to revise a final decision");
        if("VIOLATION".equals(result) && db.rows("SELECT id FROM evidences WHERE dispute_case_id=? AND status='ACCEPTED'",caseId).isEmpty())throw conflict("A violation decision requires reviewed evidence, not silence");
        long decision=appendDecision(actor,caseId,subject,role,result,explanation,basis);
        notice("CASE_DECISION",decision,subject,"DECISION_FINAL","平台已记录你的最终责任决定。7个自然日申诉期从本条通知成功送达起算。");
        for(long user:parties(reservation))if(user!=subject)notice("DISPUTE_CASE",caseId,user,"CASE_RESPONSIBILITY_RECORDED_"+decision,"平台已记录案件责任处理结果，请查看案件详情；每人的申诉期以其本人责任通知为准。");
        db.change("UPDATE dispute_cases SET status='DECIDED' WHERE id=?",caseId);
        audit(actor,"CASE_RESPONSIBILITY_DECIDED","CASE_DECISION",decision,"subject="+subject+"; result="+result);return decision;
    }
    public long appendDecision(AuthenticatedUser actor,long caseId,long subject,String role,String result,String explanation,String basis) {
        long decision=ids.nextId();int round=((Number)db.one("SELECT COALESCE(MAX(decision_round),0)+1 AS next FROM case_decisions WHERE dispute_case_id=? AND subject_role=?",caseId,role).get("next")).intValue();
        db.change("INSERT INTO case_decisions(id,dispute_case_id,subject_role,subject_user_id,decision_round,responsibility_result,decision_text,basis,is_final,decided_by) VALUES (?,?,?,?,?,?,?,?,1,?)",decision,caseId,role,subject,round,result,text(explanation,10000),text(basis,10000),actor.id());return decision;
    }
    /** REEXAMINATION is the bounded wire category for both concrete review tables. */
    public Map<String,Object> currentDecision(Map<String,Object> decision) {
        return db.one("SELECT * FROM case_decisions WHERE dispute_case_id=? AND subject_user_id=? AND is_final=1 ORDER BY decision_round DESC,id DESC LIMIT 1",id(decision,"dispute_case_id"),id(decision,"subject_user_id"));
    }
    public void requireCurrentDecision(Map<String,Object> decision) {
        if(id(currentDecision(decision),"id")!=id(decision,"id"))throw conflict("This decision was superseded; use the current final decision");
    }
    public String resolveOwner(String type,long owner) {
        if(!"REEXAMINATION".equals(type))return type;
        var matches=db.rows("SELECT 'REEXAMINATION' AS kind FROM reexaminations WHERE id=? UNION ALL SELECT 'ACCOUNT_ASSOCIATION_REEXAMINATION' AS kind FROM account_association_reexaminations WHERE id=?",owner,owner);
        if(matches.size()!=1)throw new com.neighbortrade.module.notification.service.NotificationDeliverySupport.InvariantFailure("Review id must resolve to exactly one concrete owner");
        return matches.get(0).get("kind").toString();
    }
    public String reviewKind(AuthenticatedUser actor,long id) {
        if(db.rows("SELECT id FROM reexaminations WHERE id=? UNION ALL SELECT id FROM account_association_reexaminations WHERE id=?",id,id).isEmpty())throw new ApiException(ErrorCode.NOT_FOUND);
        String type=resolveOwner("REEXAMINATION",id);
        if("REEXAMINATION".equals(type)) {
            var review=db.one("SELECT * FROM reexaminations WHERE id=?",id);var decision=db.one("SELECT * FROM case_decisions WHERE id=?",id(review,"original_decision_id"));
            var dispute=db.one("SELECT * FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));read(actor,db.one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id")));
        } else {
            var review=db.one("SELECT * FROM account_association_reexaminations WHERE id=?",id);var parent=db.one("SELECT * FROM account_association_cases WHERE id=?",id(review,"association_case_id"));
            if(!isAdmin(actor) && actor.id()!=id(parent,"primary_user_id") && actor.id()!=id(parent,"suspected_user_id"))throw new ApiException(ErrorCode.FORBIDDEN);
        }
        return type;
    }
    public static String wireType(String type) { return "ACCOUNT_ASSOCIATION_REEXAMINATION".equals(type)?"REEXAMINATION":type; }
    public Map<String,Object> lockOwner(String type,long owner) {
        return switch(type) {
            case "DISPUTE_CASE" -> lockCase(owner);
            case "CASE_DECISION" -> { var head=db.one("SELECT * FROM case_decisions WHERE id=?",owner);lockCase(id(head,"dispute_case_id"));yield db.one("SELECT * FROM case_decisions WHERE id=? FOR UPDATE",owner); }
            case "APPEAL" -> { var head=db.one("SELECT * FROM appeals WHERE id=?",owner);lockOwner("CASE_DECISION",id(head,"case_decision_id"));yield db.one("SELECT * FROM appeals WHERE id=? FOR UPDATE",owner); }
            case "REEXAMINATION" -> { var head=db.one("SELECT * FROM reexaminations WHERE id=?",owner);lockOwner("APPEAL",id(head,"appeal_id"));yield db.one("SELECT * FROM reexaminations WHERE id=? FOR UPDATE",owner); }
            case "ACCOUNT_ASSOCIATION_CASE" -> db.one("SELECT * FROM account_association_cases WHERE id=? FOR UPDATE",owner);
            case "ACCOUNT_ASSOCIATION_APPEAL" -> { var head=db.one("SELECT * FROM account_association_appeals WHERE id=?",owner);lockOwner("ACCOUNT_ASSOCIATION_CASE",id(head,"association_case_id"));yield db.one("SELECT * FROM account_association_appeals WHERE id=? FOR UPDATE",owner); }
            case "ACCOUNT_ASSOCIATION_REEXAMINATION" -> { var head=db.one("SELECT * FROM account_association_reexaminations WHERE id=?",owner);lockOwner("ACCOUNT_ASSOCIATION_APPEAL",id(head,"appeal_id"));yield db.one("SELECT * FROM account_association_reexaminations WHERE id=? FOR UPDATE",owner); }
            default -> throw new ApiException(ErrorCode.VALIDATION_ERROR);
        };
    }
    public Map<String,Object> lockReservation(long reservationId) {
        groups.lockGroup(reservationId);
        var head=db.one("SELECT * FROM reservations WHERE id=?",reservationId);
        db.one("SELECT id FROM products WHERE id=? FOR UPDATE",id(head,"product_id"));
        return db.one("SELECT * FROM reservations WHERE id=? FOR UPDATE",reservationId);
    }
    public Map<String,Object> lockCase(long caseId) {
        var head=db.one("SELECT * FROM dispute_cases WHERE id=?",caseId);lockReservation(id(head,"reservation_id"));
        for(var link:db.rows("SELECT cancellation_request_id FROM cancellation_case_links WHERE dispute_case_id=?",caseId))
            db.one("SELECT id FROM cancellation_requests WHERE id=? FOR UPDATE",id(link,"cancellation_request_id"));
        return db.one("SELECT * FROM dispute_cases WHERE id=? FOR UPDATE",caseId);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public int assign(AuthenticatedUser actor,long caseId,int expected,Long next,String reason) {
        admin(actor);
        var row = lockCase(caseId);
        var reservation = db.one("SELECT * FROM reservations WHERE id=?",id(row,"reservation_id"));
        independent(actor,reservation);
        int version = Math.toIntExact(id(row,"assignment_version"));
        if (version != expected) throw conflict("Case assignment changed; refresh the case");
        Long previous = row.get("assigned_auditor_id")==null ? null : id(row,"assigned_auditor_id");
        long target = next==null ? actor.id() : next;
        if (previous==null && target!=actor.id()) throw conflict("Claim the case before transferring it");
        if (previous!=null && !Objects.equals(previous,actor.id()) && isEligibleAssignee(previous)) throw new ApiException(ErrorCode.FORBIDDEN);
        if (Objects.equals(previous,target)) return version;
        if (!isEligibleAssignee(target) || parties(reservation).contains(target)) throw new ApiException(ErrorCode.FORBIDDEN);
        if (db.change("UPDATE dispute_cases SET assigned_auditor_id=?,assignment_version=assignment_version+1 WHERE id=? AND assignment_version=?",
                target,caseId,version)!=1) throw conflict("Case assignment changed; refresh the case");
        audit(actor, previous==null ? "CASE_CLAIMED" : "CASE_TRANSFERRED", "DISPUTE_CASE", caseId,
                "from="+previous+"; to="+target+"; version="+(version+1)+"; "+text(reason,600));
        return version+1;
    }

    public List<Map<String,Object>> assignees(AuthenticatedUser actor,long caseId) {
        admin(actor);
        return db.rows("""
                SELECT u.id,u.display_name FROM dispute_cases c JOIN reservations r ON r.id=c.reservation_id
                JOIN users u ON u.id<>r.buyer_id AND u.id<>r.seller_id JOIN user_roles ur ON ur.user_id=u.id
                JOIN roles a ON a.id=ur.role_id WHERE c.id=? AND u.status='ACTIVE' AND a.role_code='ADMIN'
                ORDER BY u.display_name,u.id LIMIT 100
                """,caseId);
    }

    public static void requireAssignedVersion(AuthenticatedUser actor,Map<String,Object> row,Integer expected) {
        int version = Math.toIntExact(id(row,"assignment_version"));
        if (expected!=null && expected!=version) throw conflict("Case assignment changed; refresh the case");
        if (row.get("assigned_auditor_id")!=null) {
            if (expected==null) throw conflict("Case assignment version is required");
            if (actor.id()!=id(row,"assigned_auditor_id")) throw new ApiException(ErrorCode.FORBIDDEN);
        }
    }

    private boolean isEligibleAssignee(long user) {
        return !db.rows("""
                SELECT u.id FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id
                WHERE u.id=? AND u.status='ACTIVE' AND r.role_code='ADMIN'
                """,user).isEmpty();
    }

    @Transactional
    public long reviewHandover(AuthenticatedUser actor,long caseId,long report,Integer expected,String outcome,String note) {
        admin(actor);
        var row = lockCase(caseId);
        long reservation = id(row,"reservation_id");
        independent(actor,db.one("SELECT * FROM reservations WHERE id=?",reservation));
        requireAssignedVersion(actor,row,expected);
        long review = handovers.reviewLocked(actor,reservation,report,outcome,text(note,1000));
        audit(actor,"HANDOVER_REVIEW_RECORDED","DISPUTE_CASE",caseId,"report="+report+"; review="+review+"; outcome="+outcome);
        return review;
    }
    public void ensureFairOpportunity(long caseId,Map<String,Object> reservation) {
        for(long user:parties(reservation)) {
            var windows=db.rows("SELECT * FROM governance_windows WHERE owner_type='DISPUTE_CASE' AND owner_id=? AND subject_user_id=? AND phase='EVIDENCE'",caseId,user);
            if(windows.isEmpty())throw conflict("Each party must have a successful evidence notification");
            if(db.now().isBefore(time(windows.get(0),"deadline_at")) && db.rows("SELECT id FROM case_statements WHERE dispute_case_id=? AND submitter_id=?",caseId,user).isEmpty())throw conflict("Each party must have a chance to explain");
            if(db.rows("SELECT id FROM case_contact_records WHERE dispute_case_id=? AND party_user_id=?",caseId,user).isEmpty())throw conflict("Record an actual contact attempt for each party");
        }
    }
    public void extendWindow(AuthenticatedUser actor,Map<String,Object> window,LocalDateTime due,String reason) {
        if(((Number)window.get("extension_count")).intValue()!=0 || !"PENDING".equals(window.get("status")) || !db.now().isBefore(time(window,"deadline_at")))throw conflict("Only one extension before expiry is allowed");
        db.change("UPDATE governance_windows SET deadline_at=?,extension_count=1 WHERE id=?",due,id(window,"id"));
        db.change("INSERT INTO governance_window_events(id,window_id,action,old_deadline_at,new_deadline_at,reason,actor_id) VALUES (?,?,'EXTEND',?,?,?,?)",ids.nextId(),id(window,"id"),time(window,"deadline_at"),due,text(reason,2000),actor.id());
        audit(actor,"GOVERNANCE_DEADLINE_EXTENDED",window.get("owner_type").toString(),id(window,"owner_id"),"window="+id(window,"id")+"; due="+due);
    }
    public void notice(String type,long id,long recipient,String event,String content) {
        outbox.publishBusiness(wireType(type),id,recipient,event,"平台处理通知",content,type+":"+id+":"+event+":"+recipient);
    }
    public void audit(AuthenticatedUser actor,String action,String type,long id,String summary) {
        db.change("INSERT INTO audit_logs(id,actor_type,actor_id,action_type,business_type,business_id,summary) VALUES (?,?,?,?,?,?,?)",ids.nextId(),actor==null?"SYSTEM":isAdmin(actor)?"ADMIN":"USER",actor==null?null:actor.id(),action,wireType(type),id,wireType(type).equals(type)?summary:"ownerKind="+type+"; "+summary);
    }
    public static List<Long> parties(Map<String,Object> reservation) { return List.of(id(reservation,"buyer_id"),id(reservation,"seller_id")); }
    public static boolean isAdmin(AuthenticatedUser actor) { return actor!=null && actor.roles().contains("ADMIN"); }
    public static void admin(AuthenticatedUser actor) { if(!isAdmin(actor))throw new ApiException(ErrorCode.FORBIDDEN); }
    public static void party(AuthenticatedUser actor,Map<String,Object> reservation) { if(actor==null || !parties(reservation).contains(actor.id()))throw new ApiException(ErrorCode.FORBIDDEN); }
    public static void read(AuthenticatedUser actor,Map<String,Object> reservation) { if(!isAdmin(actor))party(actor,reservation); }
    public static void independent(AuthenticatedUser actor,Map<String,Object> reservation) { if(parties(reservation).contains(actor.id()))throw new ApiException(ErrorCode.FORBIDDEN,"An independent administrator is required"); }
    public static String abbreviate(String value,int max) { String full=text(value,20000);return full.length()<=max?full:full.substring(0,max-12)+"…（详见业务记录）"; }
    public static String text(String value,int max) { if(value==null || value.isBlank() || value.length()>max)throw new ApiException(ErrorCode.VALIDATION_ERROR);return value.strip(); }
    public static ApiException conflict(String message) { return new ApiException(ErrorCode.CONFLICT,message); }
}
