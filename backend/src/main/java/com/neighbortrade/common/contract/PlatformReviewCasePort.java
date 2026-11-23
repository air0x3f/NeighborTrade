package com.neighbortrade.common.contract;

/** Invoked inside the cancellation escalation transaction after its business locks. */
public interface PlatformReviewCasePort {
    void openForCancellation(Long requestId);
}
