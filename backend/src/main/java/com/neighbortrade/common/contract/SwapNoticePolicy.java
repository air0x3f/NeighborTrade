package com.neighbortrade.common.contract;

public interface SwapNoticePolicy {
    boolean valid(long recipient,String dedupe);
}
