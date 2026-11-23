package com.neighbortrade.module.dispute.service;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class CalendarBootstrap {
    private final BusinessCalendarService calendar;
    public CalendarBootstrap(BusinessCalendarService calendar) { this.calendar=calendar; }
    @EventListener(ApplicationReadyEvent.class)
    public void initialize() { calendar.installBundled(); }
}
