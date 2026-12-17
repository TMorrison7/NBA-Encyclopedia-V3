package com.nbaencyclopedia.review.cases;

public enum CaseType {
    RECORD_NEW, RECORD_EDIT, AUTHOR_APPLICATION, ADOPTION, FLAGGED_COMMENT, DELETION_TRIAL, POLL_TIEBREAK, LINK_REMOVAL;

    public boolean isRecordCase() {
        return this == RECORD_NEW || this == RECORD_EDIT;
    }
}
