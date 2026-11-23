package com.neighbortrade.module.reservation.service;

import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;
import com.neighbortrade.module.notification.service.BusinessTaskHandler;
import com.neighbortrade.module.notification.service.BusinessNotificationDelivery;
import org.springframework.stereotype.Component;

/** Delegates through injected Spring service proxies, preserving transaction boundaries. */
@Component
public class ReservationTaskAdapter implements BusinessTaskHandler, BusinessNotificationDelivery {
    private final ReservationService reservations;
    private final CancellationService cancellations;
    public ReservationTaskAdapter(ReservationService reservations, CancellationService cancellations) {
        this.reservations=reservations; this.cancellations=cancellations;
    }
    @Override public boolean supports(String type) {
        return "RESERVATION_RESPONSE_TIMEOUT".equals(type) || type.startsWith("CANCELLATION_");
    }
    @Override public void execute(ClaimedTask claim) {
        if ("RESERVATION_RESPONSE_TIMEOUT".equals(claim.taskType())) reservations.expireFromTask(claim.businessId());
        else cancellations.runTask(claim);
    }
    @Override public String businessType() { return "CANCELLATION_REQUEST"; }
    @Override public void deliver(ClaimedTask claim) { cancellations.send(claim); }
}
