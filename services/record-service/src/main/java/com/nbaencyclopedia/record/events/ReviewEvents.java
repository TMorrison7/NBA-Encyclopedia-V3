package com.nbaencyclopedia.record.events;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The review.events.v1 payloads this service reacts to, written from
 * contracts/schemas/review. This service does not import review-service classes:
 * the JSON contract is the only thing the two share. Unknown fields are ignored,
 * so review can add fields without breaking us.
 */
public final class ReviewEvents {

    private ReviewEvents() {}

    public static final String TOPIC = "review.events.v1";

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReviewCaseOpened(UUID caseId, String caseType, UUID subjectId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReviewStarted(UUID caseId, String caseType, UUID subjectId, Instant deadlineAt) {}

    /** Shared shape of RecordAccepted and RecordRejectedByTimeout. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RecordDecision(UUID caseId, UUID recordId, UUID versionId, String decidedBy, int approvals) {}

    public static boolean isRecordCase(String caseType) {
        return "RECORD_NEW".equals(caseType) || "RECORD_EDIT".equals(caseType);
    }
}
