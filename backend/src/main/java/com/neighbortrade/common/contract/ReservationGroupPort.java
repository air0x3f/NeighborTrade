package com.neighbortrade.common.contract;

/** Coordinates an accepted exchange without exposing its implementation to governance. */
public interface ReservationGroupPort {
    void lockGroup(long reservationId);
    void requirePrimary(long reservationId);
    void requireStandalone(long reservationId);
    void transitionPartner(long reservationId,String from,String to,String reason);
    void completePartner(long reservationId);
}
