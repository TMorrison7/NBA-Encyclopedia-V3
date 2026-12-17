package com.nbaencyclopedia.review.cases;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One thing admins vote on. Its state machine is design figure 12:
 * PENDING (queued) -> IN_REVIEW (clock running) -> SUCCEEDED / TIMED_OUT / OVERRIDDEN.
 *
 * Every method that changes it checks the current state first. That is what makes
 * a late vote, a late deadline tick or a repeated override harmless: they find the
 * case already decided and do nothing.
 */
@Entity
@Table(name = "review_case")
public class ReviewCase {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "case_type", nullable = false)
    private CaseType caseType;

    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;

    @Column(name = "subject_owner_id")
    private UUID subjectOwnerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CaseState state;

    @Enumerated(EnumType.STRING)
    private Outcome outcome;

    @Column(name = "required_votes", nullable = false)
    private int requiredVotes;

    @Column(name = "review_window", nullable = false)
    private String reviewWindow;

    /** Kept on the row so that every vote changes the row, and so bumps @Version. */
    @Column(nullable = false)
    private int approvals;

    @Column(name = "queued_at", nullable = false)
    private Instant queuedAt;

    @Column(name = "review_started_at")
    private Instant reviewStartedAt;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "decided_by")
    private DecidedBy decidedBy;

    @Column(name = "override_by")
    private UUID overrideBy;

    @Column(name = "override_reason", length = 1000)
    private String overrideReason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload_json", nullable = false)
    private String payloadJson;

    /**
     * Optimistic locking. Two admins casting the 5th vote at the same moment both read
     * version N; the first commit makes it N+1 and the second fails, retries, and finds
     * the case already SUCCEEDED. Only one outcome event is ever written.
     */
    @Version
    private Long version;

    protected ReviewCase() {
        // for JPA
    }

    public static ReviewCase open(UUID id, CaseType type, UUID subjectId, UUID subjectOwnerId, ReviewPolicy policy,
                                  String payloadJson, Instant now) {
        ReviewCase c = new ReviewCase();
        c.id = id;
        c.caseType = type;
        c.subjectId = subjectId;
        c.subjectOwnerId = subjectOwnerId;
        c.state = CaseState.PENDING;
        c.requiredVotes = policy.getRequiredVotes();
        c.reviewWindow = policy.getReviewWindow().toString();
        c.queuedAt = now;
        c.payloadJson = payloadJson;
        return c;
    }

    /** Leaves the queue; the clock starts now. */
    void start(Instant now) {
        if (state != CaseState.PENDING) {
            return;
        }
        state = CaseState.IN_REVIEW;
        reviewStartedAt = now;
        deadlineAt = now.plus(Duration.parse(reviewWindow));
    }

    /** Counts one approval. Returns true if this vote reached the quorum. */
    boolean approve(Instant now) {
        if (state != CaseState.IN_REVIEW) {
            throw ReviewProblems.notOpenForVotes(state);
        }
        approvals++;
        if (approvals >= requiredVotes) {
            decide(CaseState.SUCCEEDED, Outcome.ACCEPTED, DecidedBy.QUORUM, now);
            return true;
        }
        return false;
    }

    /** The window ended without enough approvals. Returns false if the case was already decided. */
    boolean timeOut(Instant now) {
        if (state != CaseState.IN_REVIEW || deadlineAt == null || deadlineAt.isAfter(now)) {
            return false;
        }
        decide(CaseState.TIMED_OUT, Outcome.UNACCEPTED, DecidedBy.TIMEOUT, now);
        return true;
    }

    /** The super admin decides an open case. Clears the deadline, so the clock can't fire later. */
    void override(Outcome chosen, UUID superAdminId, String reason, Instant now) {
        decide(CaseState.OVERRIDDEN, chosen, DecidedBy.OVERRIDE, now);
        overrideBy = superAdminId;
        overrideReason = reason;
    }

    private void decide(CaseState end, Outcome result, DecidedBy by, Instant now) {
        state = end;
        outcome = result;
        decidedBy = by;
        decidedAt = now;
        deadlineAt = null;
    }

    public UUID getId() { return id; }
    public CaseType getCaseType() { return caseType; }
    public UUID getSubjectId() { return subjectId; }
    public UUID getSubjectOwnerId() { return subjectOwnerId; }
    public CaseState getState() { return state; }
    public Outcome getOutcome() { return outcome; }
    public int getRequiredVotes() { return requiredVotes; }
    public int getApprovals() { return approvals; }
    public Instant getQueuedAt() { return queuedAt; }
    public Instant getDeadlineAt() { return deadlineAt; }
    public Instant getDecidedAt() { return decidedAt; }
    public DecidedBy getDecidedBy() { return decidedBy; }
    public UUID getOverrideBy() { return overrideBy; }
    public String getPayloadJson() { return payloadJson; }
}
