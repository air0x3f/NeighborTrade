package com.neighbortrade.common.contract;

/** Called synchronously in the committed trade's transaction. */
public interface ReviewPeriodPort {
    void open(long reservation);
}
