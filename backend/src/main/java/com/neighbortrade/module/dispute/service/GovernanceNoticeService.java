package com.neighbortrade.module.dispute.service;

import com.neighbortrade.module.notification.repository.NotificationRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.service.NotificationDeliverySupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;
import static com.neighbortrade.module.dispute.repository.GovernanceRepository.*;

@Service
public class GovernanceNoticeService {
    private final GovernanceCaseService cases;
    private final GovernanceWindowService windows;
    private final NotificationRepository notifications;
    private final NotificationDeliverySupport delivery;
    public GovernanceNoticeService(GovernanceCaseService cases,GovernanceWindowService windows,NotificationRepository notifications,NotificationDeliverySupport delivery) {
        this.cases=cases;this.windows=windows;this.notifications=notifications;this.delivery=delivery;
    }
    private boolean validRecipient(String type,Map<String,Object> owner,long user,String event) {
        if((event.equals("REEXAM_APPLICANT_REPLY") || event.equals("REEXAM_COUNTERPARTY_REPLY")) &&
           (event.equals("REEXAM_APPLICANT_REPLY")!=(id(owner,"applicant_id")==user)))return false;
        return switch(type) {
            case "DISPUTE_CASE" -> GovernanceCaseService.parties(cases.store().one("SELECT * FROM reservations WHERE id=?",id(owner,"reservation_id"))).contains(user);
            case "CASE_DECISION" -> id(owner,"subject_user_id")==user;
            case "APPEAL" -> { var decision=cases.store().one("SELECT * FROM case_decisions WHERE id=?",id(owner,"case_decision_id"));var dispute=cases.store().one("SELECT * FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));yield GovernanceCaseService.parties(cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id"))).contains(user); }
            case "ACCOUNT_ASSOCIATION_APPEAL" -> { var parent=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id(owner,"association_case_id"));yield id(parent,"primary_user_id")==user || id(parent,"suspected_user_id")==user; }
            case "REEXAMINATION" -> { var decision=cases.store().one("SELECT dispute_case_id FROM case_decisions WHERE id=?",id(owner,"original_decision_id"));var dispute=cases.store().one("SELECT reservation_id FROM dispute_cases WHERE id=?",id(decision,"dispute_case_id"));yield GovernanceCaseService.parties(cases.store().one("SELECT * FROM reservations WHERE id=?",id(dispute,"reservation_id"))).contains(user); }
            case "ACCOUNT_ASSOCIATION_CASE" -> id(owner,"primary_user_id")==user || id(owner,"suspected_user_id")==user;
            case "ACCOUNT_ASSOCIATION_REEXAMINATION" -> { var parent=cases.store().one("SELECT * FROM account_association_cases WHERE id=?",id(owner,"association_case_id"));yield id(parent,"primary_user_id")==user || id(parent,"suspected_user_id")==user; }
            default -> false;
        };
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void send(ClaimedTask claim) {
        var head=notifications.findById(claim.businessId()).orElseThrow();
        String ownerType=cases.resolveOwner(head.businessType(),head.businessId());
        var owner=cases.lockOwner(ownerType,head.businessId());
        if(!ownerType.equals(cases.resolveOwner(head.businessType(),head.businessId())))throw new NotificationDeliverySupport.InvariantFailure("Concrete review association changed after locking");
        var row=delivery.lock(head.id());
        if(!java.util.Objects.equals(head.businessType(),row.businessType()) || !java.util.Objects.equals(head.businessId(),row.businessId()))throw new NotificationDeliverySupport.InvariantFailure("Governance notice association changed");
        String event=row.notificationType();
        if((event.equals("CASE_EVIDENCE_REQUESTED") && !ownerType.equals("DISPUTE_CASE"))
            || (event.equals("ASSOCIATION_EVIDENCE_REQUESTED") && !ownerType.equals("ACCOUNT_ASSOCIATION_CASE"))
            || (event.equals("DECISION_FINAL") && !ownerType.equals("CASE_DECISION"))
            || (event.equals("ASSOCIATION_DECIDED") && !ownerType.equals("ACCOUNT_ASSOCIATION_CASE"))
            || (event.startsWith("REEXAM_") && !Set.of("REEXAMINATION","ACCOUNT_ASSOCIATION_REEXAMINATION").contains(ownerType)))throw new NotificationDeliverySupport.InvariantFailure("Governance notification type does not match owner kind");
        if(!validRecipient(ownerType,owner,row.recipientId(),row.notificationType()))throw new NotificationDeliverySupport.InvariantFailure("Governance notice recipient does not match its business owner");
        if("PENDING".equals(row.deliveryStatus()) && row.notificationType().equals("CASE_EVIDENCE_REQUESTED") && Set.of("DECIDED","APPEALED","CLOSED").contains(owner.get("status"))) {
            delivery.suppressClaim(claim,row,"SUPPRESSED_CASE_EVIDENCE_CLOSED");return;
        }
        var sent=delivery.deliver(row);
        if("SENT".equals(sent.deliveryStatus())) {
            String phase=null;int hours=0;
            switch(sent.notificationType()) {
                case "CASE_EVIDENCE_REQUESTED","ASSOCIATION_EVIDENCE_REQUESTED" -> {phase="EVIDENCE";hours=48;}
                case "DECISION_FINAL","ASSOCIATION_DECIDED" -> {phase="APPEAL_WINDOW";hours=168;}
                case "REEXAM_COUNTERPARTY_REPLY" -> {phase="COUNTERPARTY_REPLY";hours=48;}
                case "REEXAM_APPLICANT_REPLY" -> {phase="APPLICANT_REPLY";hours=24;}
                default -> { }
            }
            if(phase!=null) {
                if("SENT".equals(row.deliveryStatus())) {
                    var existing=cases.store().rows("SELECT * FROM governance_windows WHERE owner_type=? AND owner_id=? AND subject_user_id=? AND phase=?",ownerType,row.businessId(),row.recipientId(),phase);
                    if(existing.size()!=1 || !time(existing.get(0),"started_at").equals(row.sentAt()) || !time(existing.get(0),"original_deadline_at").equals(row.sentAt().plusHours(hours)))throw new NotificationDeliverySupport.InvariantFailure("Successful governance notice deadline mismatch");
                } else windows.open(ownerType,sent.businessId(),sent.recipientId(),phase,sent.id(),sent.sentAt(),hours,false);
            }
        }
        delivery.complete(claim,sent);
    }
}
