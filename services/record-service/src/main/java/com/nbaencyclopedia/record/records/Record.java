package com.nbaencyclopedia.record.records;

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
        if (versions.stream().anyMatch(v -> v.getStatus() == VersionStatus.PENDING || v.getStatus() == VersionStatus.IN_REVIEW)) {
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

    public boolean isOwnedBy(UUID userId) {
        return ownership == Ownership.OWNED && userId.equals(authorId);
    }

    public Optional<RecordVersion> currentDraft() {
        return versions.stream().filter(v -> v.getStatus() == VersionStatus.DRAFT)
                .max(Comparator.comparingInt(RecordVersion::getNumber));
    }

    public Optional<RecordVersion> liveVersion() {
        return versions.stream().filter(v -> v.getId().equals(liveVersionId)).findFirst();
    }

    public boolean isPublic() {
        return lifecycle == Lifecycle.ACTIVE && liveVersionId != null;
    }

    public UUID getId() { return id; }
    public RecordType getType() { return type; }
    public UUID getAuthorId() { return authorId; }
    public Ownership getOwnership() { return ownership; }
    public Lifecycle getLifecycle() { return lifecycle; }
    public List<RecordVersion> getVersions() { return List.copyOf(versions); }
}
