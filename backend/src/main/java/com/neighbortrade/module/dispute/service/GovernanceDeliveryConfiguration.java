package com.neighbortrade.module.dispute.service;
import com.neighbortrade.module.notification.service.BusinessNotificationDelivery;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import org.springframework.context.annotation.*;

@Configuration
public class GovernanceDeliveryConfiguration {
    private BusinessNotificationDelivery adapter(String type,GovernanceNoticeService service) {
        return new BusinessNotificationDelivery() {
            public String businessType() { return type; }
            public void deliver(ClaimedTask task) { service.send(task); }
        };
    }
    @Bean BusinessNotificationDelivery disputeDelivery(GovernanceNoticeService s) { return adapter("DISPUTE_CASE",s); }
    @Bean BusinessNotificationDelivery decisionDelivery(GovernanceNoticeService s) { return adapter("CASE_DECISION",s); }
    @Bean BusinessNotificationDelivery appealDelivery(GovernanceNoticeService s) { return adapter("APPEAL",s); }
    @Bean BusinessNotificationDelivery reexamDelivery(GovernanceNoticeService s) { return adapter("REEXAMINATION",s); }
    @Bean BusinessNotificationDelivery associationDelivery(GovernanceNoticeService s) { return adapter("ACCOUNT_ASSOCIATION_CASE",s); }
    @Bean BusinessNotificationDelivery associationAppealDelivery(GovernanceNoticeService s) { return adapter("ACCOUNT_ASSOCIATION_APPEAL",s); }
    @Bean BusinessNotificationDelivery associationReexamDelivery(GovernanceNoticeService s) { return adapter("ACCOUNT_ASSOCIATION_REEXAMINATION",s); }
}
