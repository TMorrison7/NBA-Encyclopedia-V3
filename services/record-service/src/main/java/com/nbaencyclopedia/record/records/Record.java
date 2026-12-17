package com.nbaencyclopedia.record.records;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * The record aggregate: the record plus all its versions, saved together.
 * Every rule about drafts lives here, so controllers and services can't break them.
 */
@Entity
@Table(name = "record")
public class Record {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RecordType type;

    /** The author's userId from identity-service. A plain id: no join across services. */
    @Column(name = "author_id")
    private UUID authorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Ownership ownership;

    @Column(name = "live_version_id")
    private UUID liveVersionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Lifecycle lifecycle;

    @Column(name = "resubmit_after")
    private Instant resubmitAfter;

    @OneToMany(mappedBy = "record", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<RecordVersion> versions = new ArrayList<>();

    @Version
    private Long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Record() {
        // for JPA
    }

    /** A new record starts as version 1, in DRAFT. Nobody else can see it yet. */
    public static Record create(UUID id, UUID firstVersionId, RecordType type, UUID authorId,
                                RecordVersion.Content content, Instant now) {
        Record record = new Record();
        record.id = id;
        record.type = type;
        record.authorId = authorId;
        record.ownership = Ownership.OWNED;
        record.lifecycle = Lifecycle.ACTIVE;
        record.createdAt = now;
        record.updatedAt = now;
        record.versions.add(new RecordVersion(firstVersionId, record, 1, content, now));
        return record;
    }

    /**
     * Saves the author's working copy. Updates the open draft if there is one; otherwise
     * starts a new draft version (an edit). While a version is waiting for or in review,
     * no new draft can start, so one record never has two submissions at once.
     */
    public RecordVersion saveDraft(UUID newVersionId, RecordVersion.Content content, Instant now) {
        if (underReview().isPresent()) {
            throw RecordProblems.reviewInProgress();
        }
        RecordVersion draft = currentDraft().orElseGet(() -> {
            int next = versions.stream().mapToInt(RecordVersion::getNumber).max().orElse(0) + 1;
            RecordVersion created = new RecordVersion(newVersionId, this, next, content, now);
            versions.add(created);
            return created;
        });
        draft.apply(content, now);
        updatedAt = now;
        return draft;
    }

    /**
     * Sends the open draft to review: DRAFT to PENDING. An edit is a submission on a record
     * that already has a live version. Only an edit can hide the live version while it is
     * reviewed; a new record has nothing public to keep.
     */
    public RecordVersion submit(boolean keepPreviousVisible, Instant now) {
        if (underReview().isPresent()) {
            throw RecordProblems.reviewInProgress();
        }
        if (resubmitAfter != null && now.isBefore(resubmitAfter)) {
            throw RecordProblems.resubmitTooEarly(resubmitAfter);
        }
        RecordVersion draft = currentDraft().orElseThrow(RecordProblems::nothingToSubmit);
        draft.submit(!isEdit() || keepPreviousVisible, now);
        updatedAt = now;
        return draft;
    }

    /** Review opened a case for the version waiting in the queue. */
    public boolean reviewOpened(UUID caseId, Instant now) {
        return underReview().map(v -> v.linkCase(caseId, now)).orElse(false);
    }

    /** The case left the queue: admins are voting now. */
    public boolean reviewStarted(Instant now) {
        return underReview().map(v -> v.startReview(now)).orElse(false);
    }

    /**
     * 5 approvals (or the super admin): this version goes live and the previous live
     * version is SUPERSEDED. Returns the accepted version, or empty if it was already decided.
     */
    public Optional<RecordVersion> accept(UUID versionId, Instant now) {
        Optional<RecordVersion> accepted = underReview().filter(v -> v.getId().equals(versionId));
        accepted.ifPresent(version -> {
            liveVersion().ifPresent(previous -> previous.supersede(now));
            version.decide(VersionStatus.ACCEPTED, now);
            liveVersionId = version.getId();
            resubmitAfter = null;
            updatedAt = now;
        });
        return accepted;
    }

    /**
     * Not accepted in time. The author can submit again after the cooldown. If the edit hid
     * the live version, it is public again automatically: isPublic() only hides a record
     * while an edit is under review (the saga's one compensating step).
     */
    public Optional<RecordVersion> unaccept(UUID versionId, Duration cooldown, Instant now) {
        Optional<RecordVersion> rejected = underReview().filter(v -> v.getId().equals(versionId));
        rejected.ifPresent(version -> {
            version.decide(VersionStatus.UNACCEPTED, now);
            resubmitAfter = now.plus(cooldown);
            updatedAt = now;
        });
        return rejected;
    }

    public boolean isEdit() {
        return liveVersionId != null;
    }

    /** At most one version is ever PENDING or IN_REVIEW: submit and saveDraft refuse otherwise. */
    public Optional<RecordVersion> underReview() {
        return versions.stream().filter(RecordVersion::isUnderReview).findFirst();
    }

    public boolean isOwnedBy(UUID userId) {
        return ownership == Ownership.OWNED && userId.equals(authorId);
    }

    public Optional<RecordVersion> currentDraft() {
        return versions.stream().filter(v -> v.getStatus() == VersionStatus.DRAFT)
                .max(Comparator.comparingInt(RecordVersion::getNumber));
    }

    public Optional<RecordVersion> latestWithStatus(VersionStatus status) {
        return versions.stream().filter(v -> v.getStatus() == status)
                .max(Comparator.comparingInt(RecordVersion::getNumber));
    }

    public Optional<RecordVersion> liveVersion() {
        return versions.stream().filter(v -> v.getId().equals(liveVersionId)).findFirst();
    }

    /**
     * Public when it has a live version, unless the author chose to hide it while
     * an edit is pending or in review (keepPreviousVisible = false).
     */
    public boolean isPublic() {
        boolean hiddenForReview = underReview().map(v -> !v.isKeepPreviousVisible()).orElse(false);
        return lifecycle == Lifecycle.ACTIVE && liveVersionId != null && !hiddenForReview;
    }

    public UUID getId() { return id; }
    public RecordType getType() { return type; }
    public UUID getAuthorId() { return authorId; }
    public Ownership getOwnership() { return ownership; }
    public Lifecycle getLifecycle() { return lifecycle; }
    public Instant getResubmitAfter() { return resubmitAfter; }
    public List<RecordVersion> getVersions() { return List.copyOf(versions); }
}
