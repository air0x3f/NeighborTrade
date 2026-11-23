package com.neighbortrade.module.dispute.service;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import static com.neighbortrade.module.dispute.repository.GovernanceRepository.id;

@Component
public class GovernanceDeadlinePoller {
    private final GovernanceCaseService cases;
    private final GovernanceWindowService windows;
    private final AppealService appeals;
    private final AssociationService associations;
    private final PunishmentService punishments;
    @Value("${neighbortrade.tasks.enabled:true}") private boolean enabled;
    public GovernanceDeadlinePoller(GovernanceCaseService cases,GovernanceWindowService windows,AppealService appeals,AssociationService associations,PunishmentService punishments) { this.cases=cases;this.windows=windows;this.appeals=appeals;this.associations=associations;this.punishments=punishments; }
    @Scheduled(fixedDelay=30000)
    public void poll() {
        if(!enabled)return;
        try { punishments.expireDue(); } catch(RuntimeException e) { org.slf4j.LoggerFactory.getLogger(getClass()).error("Punishment expiry requires attention",e); }
        for(String kind:new String[]{"REEXAMINATION","ACCOUNT_ASSOCIATION_REEXAMINATION"}) {
            String table="REEXAMINATION".equals(kind)?"reexaminations":"account_association_reexaminations";
            for(var row:cases.store().rows("SELECT r.id FROM "+table+" r WHERE r.status='IN_PROGRESS' AND EXISTS (SELECT 1 FROM governance_windows w WHERE w.owner_type=? AND w.owner_id=r.id AND w.phase='COUNTERPARTY_REPLY' AND (w.status IN ('COMPLETED','OVERDUE') OR w.deadline_at<=UTC_TIMESTAMP(3))) AND NOT EXISTS(SELECT 1 FROM notifications n WHERE n.business_type=? AND n.business_id=r.id AND n.notification_type='REEXAM_APPLICANT_REPLY') ORDER BY r.id LIMIT 50",kind,GovernanceCaseService.wireType(kind))) {
                try { if("REEXAMINATION".equals(kind))appeals.advanceResponses(id(row,"id"));else associations.advanceResponses(id(row,"id")); }
                catch(RuntimeException e) { org.slf4j.LoggerFactory.getLogger(getClass()).error("Review response handoff {} requires attention",id(row,"id"),e); }
            }
        }
        for(var row:cases.store().rows("SELECT id FROM governance_windows WHERE status='PENDING' AND deadline_at<=UTC_TIMESTAMP(3) ORDER BY deadline_at,id LIMIT 50")) {
            try { windows.expire(id(row,"id")); } catch(RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(getClass()).error("Governance deadline {} requires attention",id(row,"id"),e);
            }
        }
    }
}
