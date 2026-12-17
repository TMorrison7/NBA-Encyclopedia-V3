package com.nbaencyclopedia.record.records;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.record.config.Ids;
import com.nbaencyclopedia.record.security.CurrentUser;

/** Use cases for records. Each public method is one transaction. */
@Service
public class RecordService {

    private final RecordRepository records;
    private final Clock clock;

    RecordService(RecordRepository records, Clock clock) {
        this.records = records;
        this.clock = clock;
    }

    @Transactional
    public Record createDraft(CurrentUser author, RecordType type, RecordVersion.Content content) {
        author.requireActive();
        return records.save(Record.create(Ids.newId(), Ids.newId(), type, author.userId(), content, clock.instant()));
    }

    @Transactional
    public Record saveDraft(CurrentUser author, UUID recordId, RecordVersion.Content content) {
        author.requireActive();
        Record record = records.findWithVersionsById(recordId)
                .filter(r -> r.getLifecycle() == Lifecycle.ACTIVE)
                .orElseThrow(RecordProblems::notFound);
        if (!record.isOwnedBy(author.userId())) {
            throw RecordProblems.notOwner();
        }
        record.saveDraft(Ids.newId(), content, clock.instant());
        return record;
    }

    /** The public view: only records with an accepted (live) version. */
    @Transactional(readOnly = true)
    public Record getPublic(UUID recordId) {
        return records.findWithVersionsById(recordId).filter(Record::isPublic).orElseThrow(RecordProblems::notFound);
    }

    /**
     * An author's records. Anyone sees the published ones; drafts are only shown
     * to the author themselves and to admins (assumption from the design's open question 31).
     */
    @Transactional(readOnly = true)
    public List<Record> listByAuthor(UUID authorId, boolean drafts, CurrentUser viewer) {
        List<Record> mine = records.findActiveByAuthor(authorId);
        if (!drafts) {
            return mine.stream().filter(Record::isPublic).toList();
        }
        boolean allowed = viewer != null && (viewer.userId().equals(authorId) || viewer.isAdmin());
        if (!allowed) {
            throw RecordProblems.draftsArePrivate();
        }
        return mine.stream().filter(r -> r.currentDraft().isPresent()).toList();
    }
}
