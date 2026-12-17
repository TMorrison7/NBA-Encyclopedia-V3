package com.nbaencyclopedia.review.cases;

import java.time.Duration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The configurable rules for one case type (votes needed, window, queue capacity). */
@Entity
@Table(name = "review_policy")
public class ReviewPolicy {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "case_type")
    private CaseType caseType;

    @Column(name = "required_votes", nullable = false)
    private int requiredVotes;

    @Column(name = "review_window", nullable = false)
    private String reviewWindow;

    @Column(name = "in_review_capacity", nullable = false)
    private int inReviewCapacity;

    protected ReviewPolicy() {
        // for JPA
    }

    public CaseType getCaseType() { return caseType; }
    public int getRequiredVotes() { return requiredVotes; }
    public Duration getReviewWindow() { return Duration.parse(reviewWindow); }
    public int getInReviewCapacity() { return inReviewCapacity; }
}
