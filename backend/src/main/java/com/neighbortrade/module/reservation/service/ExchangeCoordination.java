package com.neighbortrade.module.reservation.service;
import com.neighbortrade.common.contract.ReservationGroupPort;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.reservation.repository.ExchangeRepository;
import com.neighbortrade.module.reservation.repository.ReservationWriteRepository;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.neighbortrade.module.reservation.repository.ExchangeRepository.id;

@Service
public class ExchangeCoordination implements ReservationGroupPort {
    private final ExchangeRepository db;
    private final ReservationWriteRepository reservations;
    private final WaitlistService waitlist;
    public ExchangeCoordination(ExchangeRepository db, ReservationWriteRepository reservations, WaitlistService waitlist) {
        this.db=db;
        this.reservations=reservations;
        this.waitlist=waitlist;
    }
    public Optional<Map<String,Object>> find(long reservation) {
        return db.rows("SELECT * FROM exchange_proposals WHERE first_reservation_id=? OR second_reservation_id=? OR id=(SELECT proposal_id FROM exchange_snapshots WHERE leg_id=?)",reservation,reservation,reservation).stream().findFirst();
    }
    private List<Map<String,Object>> members(Map<String,Object> group) {
        return db.rows("SELECT product_id,leg_id FROM exchange_snapshots WHERE proposal_id=? AND leg_id IS NOT NULL ORDER BY product_id",id(group,"id"));
    }
    @Override public void requirePrimary(long reservation) {
        find(reservation).ifPresent(row->{ if(id(row,"first_reservation_id")!=reservation)throw new ApiException(ErrorCode.CONFLICT,"Use the primary reservation of this exchange"); });
        var bundle = bundle(reservation);
        if (!bundle.isEmpty() && id(bundle.get(0), "bundle_id") != reservation) {
            throw new ApiException(ErrorCode.CONFLICT, "Use the primary reservation of this bundle");
        }
    }
    @Override public void requireStandalone(long reservation) {
        if(find(reservation).isPresent())throw new ApiException(ErrorCode.CONFLICT,"Exchange legs must be processed together");
        requirePrimary(reservation);
    }
    @Override public void lockGroup(long reservation) {
        var bundle = bundle(reservation);
        if (!bundle.isEmpty()) {
            requirePrimary(reservation);
            for (var leg : bundle) db.one("SELECT id FROM products WHERE id=? FOR UPDATE", id(leg,"product_id"));
            for (var leg : bundle.stream().sorted(Comparator.comparingLong(row -> id(row,"reservation_id"))).toList()) {
                db.one("SELECT id FROM reservations WHERE id=? FOR UPDATE", id(leg,"reservation_id"));
            }
            return;
        }
        var found=find(reservation);if(found.isEmpty())return;var head=found.get();
        if(head.get("chain_id")!=null){
            requirePrimary(reservation);
            var all=members(head);
            for(var item:all)db.one("SELECT id FROM products WHERE id=? FOR UPDATE",id(item,"product_id"));
            for(long leg:all.stream().mapToLong(i->id(i,"leg_id")).sorted().toArray())
                db.one("SELECT id FROM reservations WHERE id=? FOR UPDATE",leg);
            db.one("SELECT id FROM exchange_proposals WHERE id=? FOR UPDATE",id(head,"id"));
            return;
        }
        List<Long> products=new ArrayList<>(List.of(id(head,"offered_product_id"),id(head,"target_product_id")));products.sort(Long::compare);
        for(long product:products)db.one("SELECT id FROM products WHERE id=? FOR UPDATE",product);
        List<Long> reservations=new ArrayList<>(List.of(id(head,"first_reservation_id"),id(head,"second_reservation_id")));reservations.sort(Long::compare);
        for(long leg:reservations)db.one("SELECT * FROM reservations WHERE id=? FOR UPDATE",leg);
        var locked=db.one("SELECT * FROM exchange_proposals WHERE id=? FOR UPDATE",id(head,"id"));
        if(!Objects.equals(head.get("first_reservation_id"),locked.get("first_reservation_id")) || !Objects.equals(head.get("second_reservation_id"),locked.get("second_reservation_id")))throw new IllegalStateException("Exchange group association changed");
        requirePrimary(reservation);
    }
    @Override public void transitionPartner(long reservation,String from,String to,String reason) {
        var bundle = bundle(reservation);
        if (!bundle.isEmpty()) {
            requirePrimary(reservation);
            for (var row : bundle) {
                long leg = id(row,"reservation_id");
                if (leg == reservation) continue;
                if ("PENDING".equals(from)) {
                    switch (to) {
                        case "ACCEPTED" -> reservations.accept(leg, reason);
                        case "REJECTED" -> reservations.reject(leg, reason, reason);
                        case "CANCELLED" -> reservations.withdraw(leg, reason);
                        case "EXPIRED" -> reservations.expire(leg, reason);
                        default -> throw new IllegalStateException("Unexpected pending bundle transition");
                    }
                } else {
                    updateLeg(leg, from, to, reason);
                }
                if (Set.of("CANCELLED", "FORCE_TERMINATED", "REJECTED", "EXPIRED").contains(to)) {
                    waitlist.advanceLocked(id(row, "product_id"));
                }
            }
            return;
        }
        var found=find(reservation);if(found.isEmpty())return;requirePrimary(reservation);var row=found.get();
        if(row.get("chain_id")==null)updateLeg(id(row,"second_reservation_id"),from,to,reason);
        else for(var item:members(row)){
            long leg=id(item,"leg_id");
            if(leg!=reservation){
                updateLeg(leg,from,to,reason);
                if(Set.of("CANCELLED","FORCE_TERMINATED").contains(to))waitlist.advanceLocked(id(item,"product_id"));
            }
        }
        db.change("UPDATE exchange_proposals SET status=? WHERE id=?",to,id(row,"id"));
    }
    @Override public void completePartner(long reservation) {
        var bundle = bundle(reservation);
        if (!bundle.isEmpty()) {
            transitionPartner(reservation,"ACCEPTED","COMPLETED","Both parties confirmed bundle completion");
            for (var row : bundle) {
                if (id(row,"reservation_id") != reservation) sell(id(row,"product_id"));
            }
            return;
        }
        var found=find(reservation);if(found.isEmpty())return;var row=found.get();
        transitionPartner(reservation,"ACCEPTED","COMPLETED","Both parties confirmed exchange completion");
        if(row.get("chain_id")!=null){
            for(var i:members(row))if(id(i,"leg_id")!=reservation)sell(id(i,"product_id"));
            return;
        }
        var leg=db.one("SELECT product_id FROM reservations WHERE id=?",id(row,"second_reservation_id"));
        sell(id(leg,"product_id"));
    }

    private List<Map<String,Object>> bundle(long reservation) {
        return db.rows("""
                SELECT leg.bundle_id,leg.reservation_id,r.product_id FROM reservation_bundle_items item
                JOIN reservation_bundle_items leg ON leg.bundle_id=item.bundle_id JOIN reservations r ON r.id=leg.reservation_id
                WHERE item.reservation_id=? ORDER BY r.product_id
                """, reservation);
    }

    private void updateLeg(long leg, String from, String to, String reason) {
        boolean closed = Set.of("CANCELLED","FORCE_TERMINATED","COMPLETED").contains(to);
        String note = reason != null && reason.length() > 1000 ? "See the platform resolution record" : reason;
        int changed = db.change("UPDATE reservations SET status=?,closed_at=?,close_reason=? WHERE id=? AND status=?",
                to, closed ? db.now() : null, closed ? note : null, leg, from);
        if (changed != 1) throw new IllegalStateException("Grouped reservation status mismatch");
    }

    private void sell(long product) {
        if (db.change("UPDATE products SET listing_status='SOLD',updated_at=UTC_TIMESTAMP(3) WHERE id=? AND listing_status='LISTED'", product) != 1) {
            throw new IllegalStateException("Grouped product status mismatch");
        }
        waitlist.advanceLocked(product);
    }
}
