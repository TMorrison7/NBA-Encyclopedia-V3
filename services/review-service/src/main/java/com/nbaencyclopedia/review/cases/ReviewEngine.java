package com.nbaencyclopedia.review.cases;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.nbaencyclopedia.review.config.Ids;
import com.nbaencyclopedia.review.events.ReviewEvents.RecordAccepted;
import com.nbaencyclopedia.review.events.ReviewEvents.RecordRejectedByTimeout;
import com.nbaencyclopedia.review.events.ReviewEvents.ReviewCaseOpened;
import com.nbaencyclopedia.review.events.ReviewEvents.ReviewEvent;
import com.nbaencyclopedia.review.events.ReviewEvents.ReviewOverridden;
import com.nbaencyclopedia.review.events.ReviewEvents.ReviewStarted;
import com.nbaencyclopedia.review.outbox.OutboxWriter;
import com.nbaencyclopedia.review.security.CurrentUser;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The one engine behind every admin vote (design 11.0): open a case, queue it, start
 * its clock, count votes, decide it, and publish the outcome. Every state change and
 * its event are written in one transaction (the outbox), so they can't disagree.
 */
@Service
public class ReviewEngine {

    private static final Logger log = LoggerFactory.getLogger(ReviewEngine.class);
    private static final int MAX_ATTEMPTS = 3;

    private final ReviewCaseRepository cases;
    private final ReviewVoteRepository votes;
    private final ReviewPolicyRepository policies;
    private final AdminMemberRepository admins;
    private final OutboxWriter outbox;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final Clock clock;

    ReviewEngine(ReviewCaseRepository cases, ReviewVoteRepository votes, ReviewPolicyRepository policies,
                 AdminMemberRepository admins, OutboxWriter outbox, JdbcTemplate jdbc, TransactionTemplate tx,
                 JsonMapper json, Clock clock) {
        this.cases = cases;
        this.votes = votes;
        this.policies = policies;
        this.admins = admins;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    // ---- opening and queueing ----

    /**
     * Opens a PENDING case, then promotes from the queue if there is room.
     * The saga's correlationId is saved in the case, so events published days later
     * (a vote, the deadline) still belong to the same saga.
     */
    @Transactional
    public ReviewCase open(CaseType type, UUID subjectId, UUID ownerId, Map<String, Object> context,
                           UUID correlationId, UUID causationId) {
        ReviewPolicy policy = policies.findById(type)
                .orElseThrow(() -> new IllegalStateException("No review_policy row for " + type));
        Map<String, Object> payload = new LinkedHashMap<>(context);
        payload.put("correlationId", correlationId);
        ReviewCase opened = cases.save(ReviewCase.open(Ids.newId(), type, subjectId, ownerId, policy,
                json.writeValueAsString(payload), clock.instant()));
        publish(opened, new ReviewCaseOpened(opened.getId(), type, subjectId), causationId);
        promote(type, causationId);
        return opened;
    }

    /**
     * Moves the oldest PENDING cases to IN_REVIEW while there is room (in_review_capacity).
     * Called whenever a case opens or leaves review. The policy row lock serialises it per type.
     */
    private void promote(CaseType type, UUID causationId) {
        ReviewPolicy policy = policies.lockByCaseType(type).orElseThrow();
        long free = policy.getInReviewCapacity() - cases.countByCaseTypeAndState(type, CaseState.IN_REVIEW);
        if (free <= 0) {
            return;
        }
        Instant now = clock.instant();
        for (ReviewCase next : cases.findByCaseTypeAndStateOrderByQueuedAtAsc(type, CaseState.PENDING, Limit.of((int) free))) {
            next.start(now);
            publish(next, new ReviewStarted(next.getId(), type, next.getSubjectId(), next.getDeadlineAt()), causationId);
        }
    }

    // ---- votes ----

    /**
     * An admin approves (records are approve-only: design open question 8).
     * Voting twice is not an error: the admin's existing vote stands and the case is
     * returned as it is, so a double click or a network retry is safe.
     */
    public ReviewCase approve(CurrentUser admin, UUID caseId, String comment, String idempotencyKey) {
        admin.requireActive();
        return withRetry(() -> tx.execute(status -> {
            boolean activeAdmin = admins.findById(admin.userId()).map(AdminMember::isActive).orElse(false);
            if (!activeAdmin) {
                throw ReviewProblems.notAnActiveAdmin();
            }
            ReviewCase reviewCase = cases.findById(caseId).orElseThrow(ReviewProblems::caseNotFound);
            if (admin.userId().equals(reviewCase.getSubjectOwnerId())) {
                // Admins can't write records, but one submitted before its author was appointed can still be here.
                throw ReviewProblems.ownSubmission();
            }
            if (votes.findByCaseIdAndAdminId(caseId, admin.userId()).isPresent()) {
                return reviewCase;
            }
            Instant now = clock.instant();
            boolean quorum = reviewCase.approve(now);   // throws 409 if not IN_REVIEW
            votes.save(ReviewVote.approve(Ids.newId(), caseId, admin.userId(), comment, idempotencyKey, now));
            if (quorum) {
                publishOutcome(reviewCase, null);
                promote(reviewCase.getCaseType(), null);
            }
            return reviewCase;
        }));
    }

    // ---- the clock ----

    /**
     * Times out every IN_REVIEW case whose deadline has passed. FOR UPDATE SKIP LOCKED:
     * if two instances run this at once, each takes different rows. Nothing lives in
     * memory, so a restart loses no clock: the next run finds the overdue rows.
     */
    @Transactional
    public int expireOverdue(Instant now) {
        List<String> overdue = jdbc.queryForList("""
                SELECT BIN_TO_UUID(id) FROM review_case
                WHERE state = 'IN_REVIEW' AND deadline_at <= ?
                ORDER BY deadline_at
                LIMIT 100
                FOR UPDATE SKIP LOCKED
                """, String.class, Timestamp.from(now));
        Set<CaseType> freed = new LinkedHashSet<>();
        for (String id : overdue) {
            ReviewCase reviewCase = cases.findById(UUID.fromString(id)).orElseThrow();
            if (reviewCase.timeOut(now)) {
                publishOutcome(reviewCase, null);
                freed.add(reviewCase.getCaseType());
            }
        }
        freed.forEach(type -> promote(type, null));
        if (!overdue.isEmpty()) {
            log.info("Timed out {} review case(s)", overdue.size());
        }
        return overdue.size();
    }

    // ---- super admin override ----

    /**
     * Decides an open case (PENDING or IN_REVIEW) immediately. Publishes the normal
     * outcome event, so other services need no special handling, plus ReviewOverridden
     * for the audit trail. Repeating the same override returns the stored result.
     */
    public ReviewCase override(CurrentUser superAdmin, UUID caseId, Outcome outcome, String reason) {
        superAdmin.requireActive();
        return withRetry(() -> tx.execute(status -> {
            ReviewCase reviewCase = cases.findById(caseId).orElseThrow(ReviewProblems::caseNotFound);
            if (!reviewCase.getState().isOpen()) {
                boolean sameOverride = reviewCase.getState() == CaseState.OVERRIDDEN && reviewCase.getOutcome() == outcome;
                if (sameOverride) {
                    return reviewCase;
                }
                throw ReviewProblems.alreadyDecided(reviewCase.getState());
            }
            reviewCase.override(outcome, superAdmin.userId(), reason, clock.instant());
            publishOutcome(reviewCase, null);
            publish(reviewCase, new ReviewOverridden(reviewCase.getId(), reviewCase.getCaseType(),
                    reviewCase.getSubjectId(), outcome.name(), superAdmin.userId(), reason), null);
            promote(reviewCase.getCaseType(), null);
            return reviewCase;
        }));
    }

    // ---- admins ----

    @Transactional
    public void adminRoleChanged(UUID userId, boolean isAdmin) {
        Instant now = clock.instant();
        admins.findById(userId).ifPresentOrElse(
                member -> member.setActive(isAdmin, now),
                () -> {
                    if (isAdmin) {
                        admins.save(AdminMember.appointed(userId, now));
                    }
                });
    }

    // ---- reading ----

    @Transactional(readOnly = true)
    public List<ReviewCase> list(CaseState state, CaseType type) {
        return type == null ? cases.findByStateOrderByQueuedAtAsc(state)
                : cases.findByCaseTypeAndStateOrderByQueuedAtAsc(type, state);
    }

    @Transactional(readOnly = true)
    public ReviewCase get(UUID caseId) {
        return cases.findById(caseId).orElseThrow(ReviewProblems::caseNotFound);
    }

    @Transactional(readOnly = true)
    public List<ReviewVote> votes(UUID caseId) {
        return votes.findByCaseIdOrderByCastAtAsc(caseId);
    }

    // ---- events ----

    /** The case-type specific outcome event. Only record cases exist so far. */
    private void publishOutcome(ReviewCase reviewCase, UUID causationId) {
        if (!reviewCase.getCaseType().isRecordCase()) {
            throw new IllegalStateException("No outcome event for " + reviewCase.getCaseType() + " yet");
        }
        UUID versionId = UUID.fromString(context(reviewCase).get("versionId").asString());
        ReviewEvent event = reviewCase.getOutcome() == Outcome.ACCEPTED
                ? new RecordAccepted(reviewCase.getId(), reviewCase.getSubjectId(), versionId,
                        reviewCase.getDecidedBy(), reviewCase.getApprovals())
                : new RecordRejectedByTimeout(reviewCase.getId(), reviewCase.getSubjectId(), versionId,
                        reviewCase.getDecidedBy(), reviewCase.getApprovals());
        publish(reviewCase, event, causationId);
    }

    private void publish(ReviewCase reviewCase, ReviewEvent event, UUID causationId) {
        JsonNode correlation = context(reviewCase).get("correlationId");
        UUID correlationId = correlation == null || correlation.isNull() ? null : UUID.fromString(correlation.asString());
        outbox.append(subjectType(reviewCase.getCaseType()), reviewCase.getSubjectId(), event, correlationId, causationId);
    }

    private JsonNode context(ReviewCase reviewCase) {
        return json.readTree(reviewCase.getPayloadJson());
    }

    private static String subjectType(CaseType type) {
        return type.isRecordCase() ? "Record" : type.name();
    }

    /** A version conflict means someone changed the case first: run again on fresh data. */
    private static <T> T withRetry(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return work.get();
            } catch (OptimisticLockingFailureException | DataIntegrityViolationException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
                log.debug("Review case changed concurrently, retrying (attempt {})", attempt);
            }
        }
    }
}
