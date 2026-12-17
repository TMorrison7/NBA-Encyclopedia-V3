package com.nbaencyclopedia.review.cases;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One admin's vote on one case. The table's unique (case_id, admin_id) makes a second vote impossible. */
@Entity
@Table(name = "review_vote")
public class ReviewVote {

    @Id
    private UUID id;

    @Column(name = "case_id", nullable = false)
    private UUID caseId;

    @Column(name = "admin_id", nullable = false)
    private UUID adminId;

    @Column(nullable = false)
    private String choice;

    @Column(length = 1000)
    private String comment;

    @Column(name = "idempotency_key", length = 64)
    private String idempotencyKey;

    @Column(name = "cast_at", nullable = false)
    private Instant castAt;

    protected ReviewVote() {
        // for JPA
    }

    public static ReviewVote approve(UUID id, UUID caseId, UUID adminId, String comment, String idempotencyKey, Instant now) {
        ReviewVote vote = new ReviewVote();
        vote.id = id;
        vote.caseId = caseId;
        vote.adminId = adminId;
        vote.choice = "APPROVE";
        vote.comment = comment;
        vote.idempotencyKey = idempotencyKey;
        vote.castAt = now;
        return vote;
    }

    public UUID getAdminId() { return adminId; }
    public String getChoice() { return choice; }
    public String getComment() { return comment; }
    public Instant getCastAt() { return castAt; }
}
