package com.neighbortrade.common.contract;

/** In-transaction projection. The event carries no challenge, location or code. */
public record MeetVerified(long buyer,long seller,long root,String key) {}
