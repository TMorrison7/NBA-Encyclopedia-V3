package com.nbaencyclopedia.review.events;

import java.time.Instant;
import java.util.UUID;

import com.nbaencyclopedia.review.cases.CaseType;
import com.nbaencyclopedia.review.cases.DecidedBy;

/**
 * Payloads this service publishes on review.events.v1. They mirror
 * contracts/schemas/review/*.v1.schema.json. Keep them in step when either changes.
 */
public final class ReviewEvents {

    private ReviewEvents() {}

    public static final String TOPIC = "review.events.v1";

    public sealed interface ReviewEvent {
        String eventType();

        default int eventVersion() {
            return 1;
        }
    }

    public record ReviewCaseOpened(UUID caseId, CaseType caseType, UUID subjectId) implements ReviewEvent {
        public String eventType() { return "ReviewCaseOpened"; }
    }

    public record ReviewStarted(UUID caseId, CaseType caseType, UUID subjectId, Instant deadlineAt) implements ReviewEvent {
        public String eventType() { return "ReviewStarted"; }
    }

    public record RecordAccepted(UUID caseId, UUID recordId, UUID versionId, DecidedBy decidedBy, int approvals)
            implements ReviewEvent {
        public String eventType() { return "RecordAccepted"; }
    }

    /** Named in the design for the timeout; also used when the super admin unaccepts (decidedBy says which). */
    public record RecordRejectedByTimeout(UUID caseId, UUID recordId, UUID versionId, DecidedBy decidedBy, int approvals)
            implements ReviewEvent {
        public String eventType() { return "RecordRejectedByTimeout"; }
    }

    public record ReviewOverridden(UUID caseId, CaseType caseType, UUID subjectId, String outcome, UUID by, String reason)
            implements ReviewEvent {
        public String eventType() { return "ReviewOverridden"; }
    }
}
