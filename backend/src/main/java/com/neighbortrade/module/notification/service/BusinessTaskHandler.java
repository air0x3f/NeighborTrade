package com.neighbortrade.module.notification.service;

import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;

/** Dispatch port; claiming and failure handling stay in the notification/task module. */
public interface BusinessTaskHandler {
    boolean supports(String taskType);
    void execute(ClaimedTask claim);
}
