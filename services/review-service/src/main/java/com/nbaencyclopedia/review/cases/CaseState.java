package com.nbaencyclopedia.review.cases;

/** Design figure 12: PENDING (queued) -> IN_REVIEW (clock running) -> one of the end states. */
public enum CaseState {
    PENDING, IN_REVIEW, SUCCEEDED, TIMED_OUT, OVERRIDDEN, CANCELLED;

    public boolean isOpen() {
        return this == PENDING || this == IN_REVIEW;
    }
}
