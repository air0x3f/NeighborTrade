package com.neighbortrade.module.negotiation;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import com.neighbortrade.module.notification.service.*;
import com.neighbortrade.module.notification.repository.NotificationRepository;
import com.neighbortrade.module.notification.repository.ScheduledTaskRepository.ClaimedTask;

@Service
public class OfferDelivery implements BusinessNotificationDelivery {
    private final NotificationDeliverySupport delivery;
    private final NotificationRepository notifications;
    private final TradingStore store;
    public OfferDelivery(NotificationDeliverySupport delivery,NotificationRepository notifications,TradingStore store){
        this.delivery=delivery;this.notifications=notifications;this.store=store;
    }
    public String businessType(){return "NEGOTIATION";}
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void deliver(ClaimedTask claim){
        var head=notifications.findById(claim.businessId()).orElseThrow();
        var deal=store.one("SELECT * FROM negotiations WHERE id=? FOR UPDATE",head.businessId());
        var row=delivery.lock(head.id());
        if(!businessType().equals(row.businessType()) || !row.businessId().equals(head.businessId()))
            throw new NotificationDeliverySupport.InvariantFailure("Offer association changed");
        if("PENDING".equals(row.deliveryStatus()) && Set.of("OFFER_REMIND","OFFER_OPEN","OFFER_COUNTER").contains(row.notificationType())){
            String key=(row.notificationType().equals("OFFER_REMIND")?"remind:":"offer:")+head.businessId()+":"+deal.get("turn")+":"+row.recipientId();
            if(!key.equals(row.dedupeKey()) || !"ACTIVE".equals(deal.get("state")) ||
                !store.now().isBefore(TradingStore.time(deal,"expires")) ||
                store.count("SELECT COUNT(*) FROM negotiation_items i JOIN products p ON p.id=i.product_id WHERE i.deal_id=? AND i.revision<>p.trade_version",head.businessId())>0){
                delivery.suppressClaim(claim,row,"SUPPRESSED_OFFER_CHANGED");return;
            }
        }
        delivery.complete(claim,delivery.deliver(row));
    }
}
