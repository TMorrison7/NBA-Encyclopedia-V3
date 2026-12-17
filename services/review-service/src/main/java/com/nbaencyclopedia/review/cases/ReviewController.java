package com.nbaencyclopedia.review.cases;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.nbaencyclopedia.review.security.CurrentUser;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The admin page's review queues. Everything here is for admins only. */
@RestController
@PreAuthorize("hasRole('ADMIN')")
class ReviewController {

    private final ReviewEngine engine;
    private final JsonMapper json;

    ReviewController(ReviewEngine engine, JsonMapper json) {
        this.engine = engine;
        this.json = json;
    }

    record VoteRequest(@Size(max = 1000) String comment) {}

    record OverrideRequest(@NotNull Outcome outcome, @NotBlank @Size(max = 1000) String reason) {}

    record VoteView(UUID adminId, String choice, String comment, Instant castAt) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CaseView(UUID caseId, CaseType caseType, UUID subjectId, UUID subjectOwnerId, CaseState state,
                    Outcome outcome, int approvals, int requiredVotes, Instant queuedAt, Instant deadlineAt,
                    Instant decidedAt, DecidedBy decidedBy, JsonNode subject, List<VoteView> votes) {}

    /** GET /cases?state=IN_REVIEW&type=RECORD_NEW. state defaults to IN_REVIEW, the cases admins can vote on. */
    @GetMapping("/cases")
    List<CaseView> list(@RequestParam(defaultValue = "IN_REVIEW") CaseState state,
                        @RequestParam(required = false) CaseType type) {
        return engine.list(state, type).stream().map(c -> view(c, null)).toList();
    }

    @GetMapping("/cases/{id}")
    CaseView get(@PathVariable UUID id) {
        return view(engine.get(id), engine.votes(id));
    }

    /**
     * Approve a case. Send an Idempotency-Key header to make retries explicit; a second
     * vote by the same admin is never counted either way.
     */
    @PostMapping("/cases/{id}/votes")
    CaseView vote(@PathVariable UUID id, @Valid @RequestBody(required = false) VoteRequest request,
                  @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                  @AuthenticationPrincipal Jwt jwt) {
        ReviewCase reviewCase = engine.approve(CurrentUser.from(jwt), id,
                request == null ? null : request.comment(), idempotencyKey);
        return view(reviewCase, engine.votes(id));
    }

    @PostMapping("/cases/{id}/override")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    CaseView override(@PathVariable UUID id, @Valid @RequestBody OverrideRequest request, @AuthenticationPrincipal Jwt jwt) {
        ReviewCase reviewCase = engine.override(CurrentUser.from(jwt), id, request.outcome(), request.reason());
        return view(reviewCase, engine.votes(id));
    }

    private CaseView view(ReviewCase c, List<ReviewVote> votes) {
        JsonNode subject = json.readTree(c.getPayloadJson());
        if (subject instanceof ObjectNode object) {
            object.remove("correlationId");   // internal bookkeeping, not for the admin page
        }
        return new CaseView(c.getId(), c.getCaseType(), c.getSubjectId(), c.getSubjectOwnerId(), c.getState(),
                c.getOutcome(), c.getApprovals(), c.getRequiredVotes(), c.getQueuedAt(), c.getDeadlineAt(),
                c.getDecidedAt(), c.getDecidedBy(), subject,
                votes == null ? null : votes.stream()
                        .map(v -> new VoteView(v.getAdminId(), v.getChoice(), v.getComment(), v.getCastAt())).toList());
    }
}
