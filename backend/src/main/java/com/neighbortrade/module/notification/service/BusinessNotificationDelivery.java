package com.neighbortrade.module.notification.service;

import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;

/** Port for a business module that must gate delivery with its own row locks. */
public interface BusinessNotificationDelivery {
    String businessType();
    void deliver(ClaimedTask claim);
}
