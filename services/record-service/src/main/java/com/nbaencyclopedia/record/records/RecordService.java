package com.nbaencyclopedia.record.records;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.record.config.Ids;
import com.nbaencyclopedia.record.events.RecordEvents.RecordSubmitted;
import com.nbaencyclopedia.record.events.RecordEvents.RecordSubmitted;
import com.nbaencyclopedia.record.outbox.OutboxWriter;
import com.nbaencyclopedia.record.security.CurrentUser;

/** Use cases for records. Each public method is one transaction. */
@Service
public class RecordService {

    private final RecordRepository records;
    private final OutboxWriter outbox;
    private final Clock clock;

    RecordService(RecordRepository records, OutboxWriter outbox, Clock clock) {
        this.records = records;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional
    public Record createDraft(CurrentUser author, RecordType type, RecordVersion.Content content) {
        author.requireActive().requireNotAdmin();
        return records.save(Record.create(Ids.newId(), Ids.newId(), type, author.userId(), content, clock.instant()));
    }

    @Transactional
    public Record saveDraft(CurrentUser author, UUID recordId, RecordVersion.Content content) {
        Record record = ownedRecord(author, recordId);
        record.saveDraft(Ids.newId(), content, clock.instant());
        return record;
    }

    /**
     * DRAFT to PENDING, and RecordSubmitted into the outbox in the same transaction.
     * From here the review service takes over; the answer comes back as an event.
     */
    @Transactional
    public Record submit(CurrentUser author, UUID recordId, boolean keepPreviousVisible) {
        Record record = ownedRecord(author, recordId);
        boolean isEdit = record.isEdit();
        RecordVersion submitted = record.submit(keepPreviousVisible, clock.instant());
        outbox.append(record.getId(), new RecordSubmitted(record.getId(), submitted.getId(), isEdit,
                author.userId(), submitted.isKeepPreviousVisible(), submitted.getTitle(), record.getType()));
        return record;
    }

    private Record ownedRecord(CurrentUser author, UUID recordId) {
        author.requireActive().requireNotAdmin();
        Record record = records.findWithVersionsById(recordId)
                .filter(r -> r.getLifecycle() == Lifecycle.ACTIVE)
                .orElseThrow(RecordProblems::notFound);
        if (!record.isOwnedBy(author.userId())) {
            throw RecordProblems.notOwner();
        }
        return record;
    }

    /** The public view: only records with an accepted (live) version. */
    @Transactional(readOnly = true)
    public Record getPublic(UUID recordId) {
        return records.findWithVersionsById(recordId).filter(Record::isPublic).orElseThrow(RecordProblems::notFound);
    }

    /**
     * An author's records. Anyone sees the published ones. Work in progress (a status such
     * as DRAFT, PENDING, IN_REVIEW or UNACCEPTED) is only shown to the author themselves
     * and to admins (assumption from the design's open question 31).
     */
    @Transactional(readOnly = true)
    public List<Record> listByAuthor(UUID authorId, VersionStatus status, CurrentUser viewer) {
        List<Record> mine = records.findActiveByAuthor(authorId);
        if (status == null) {
            return mine.stream().filter(Record::isPublic).toList();
        }
        boolean allowed = viewer != null && (viewer.userId().equals(authorId) || viewer.isAdmin());
        if (!allowed) {
            throw RecordProblems.draftsArePrivate();
        }
        return mine.stream().filter(r -> r.latestWithStatus(status).isPresent()).toList();
    }
}
