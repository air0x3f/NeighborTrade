package com.neighbortrade.module.reservation.service;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Value;
@Component
public class ExchangeOfferPoller {
    private final ExchangeService exchanges;
    @Value("${neighbortrade.tasks.enabled:true}") private boolean enabled;
    public ExchangeOfferPoller(ExchangeService exchanges) { this.exchanges=exchanges; }
    @Scheduled(fixedDelay=30000) public void poll() {
        if(enabled)try {exchanges.expireOffers();}catch(RuntimeException e) {org.slf4j.LoggerFactory.getLogger(getClass()).error("Exchange offer expiry requires attention",e);}
    }
}
