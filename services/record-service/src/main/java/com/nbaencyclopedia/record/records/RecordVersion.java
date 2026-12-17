package com.nbaencyclopedia.record.records;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One version of a record's content. Only changed through its Record. */
@Entity
@Table(name = "record_version")
public class RecordVersion {

    @Id
    private UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "record_id")
    private Record record;

    @Column(nullable = false)
    private int number;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 1000)
    private String summary;

    /** Stored in a MySQL JSON column; kept as text here until the content model is designed. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "body_json", nullable = false)
    private String bodyJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VersionStatus status;

    @Column(name = "keep_previous_visible", nullable = false)
    private boolean keepPreviousVisible = true;

    @Column(name = "review_case_id")
    private UUID reviewCaseId;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RecordVersion() {
        // for JPA
    }

    RecordVersion(UUID id, Record record, int number, Content content, Instant now) {
        this.id = id;
        this.record = record;
        this.number = number;
        this.status = VersionStatus.DRAFT;
        this.createdAt = now;
        apply(content, now);
    }

    void apply(Content content, Instant now) {
        this.title = content.title();
        this.summary = content.summary();
        this.bodyJson = content.bodyJson();
        this.updatedAt = now;
    }

    // ---- review lifecycle. Each step is guarded by the current status, so a
    // ---- replayed event finds the status already moved and changes nothing.

    void submit(boolean keepPreviousVisible, Instant now) {
        this.status = VersionStatus.PENDING;
        this.keepPreviousVisible = keepPreviousVisible;
        this.submittedAt = now;
        this.updatedAt = now;
    }

    boolean linkCase(UUID caseId, Instant now) {
        if (!isUnderReview() || reviewCaseId != null) {
            return false;
        }
        this.reviewCaseId = caseId;
        this.updatedAt = now;
        return true;
    }

    boolean startReview(Instant now) {
        if (status != VersionStatus.PENDING) {
            return false;
        }
        this.status = VersionStatus.IN_REVIEW;
        this.updatedAt = now;
        return true;
    }

    void decide(VersionStatus outcome, Instant now) {
        this.status = outcome;
        this.decidedAt = now;
        this.updatedAt = now;
    }

    void supersede(Instant now) {
        this.status = VersionStatus.SUPERSEDED;
        this.updatedAt = now;
    }

    /** Waiting for review (PENDING) or being reviewed (IN_REVIEW). */
    public boolean isUnderReview() {
        return status == VersionStatus.PENDING || status == VersionStatus.IN_REVIEW;
    }

    /** The editable part of a version. */
    public record Content(String title, String summary, String bodyJson) {}

    public UUID getId() { return id; }
    public int getNumber() { return number; }
    public String getTitle() { return title; }
    public String getSummary() { return summary; }
    public String getBodyJson() { return bodyJson; }
    public VersionStatus getStatus() { return status; }
    public boolean isKeepPreviousVisible() { return keepPreviousVisible; }
    public UUID getReviewCaseId() { return reviewCaseId; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
