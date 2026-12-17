package com.nbaencyclopedia.record.records;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.record.events.RecordEvents.RecordPublished;
import com.nbaencyclopedia.record.events.RecordEvents.RecordUnaccepted;
import com.nbaencyclopedia.record.events.ReviewEvents;
import com.nbaencyclopedia.record.events.ReviewEvents.RecordDecision;
import com.nbaencyclopedia.record.events.ReviewEvents.ReviewCaseOpened;
import com.nbaencyclopedia.record.events.ReviewEvents.ReviewStarted;
import com.nbaencyclopedia.record.outbox.IncomingEvents;
import com.nbaencyclopedia.record.outbox.IncomingEvents.Envelope;
import com.nbaencyclopedia.record.outbox.OutboxWriter;

/**
 * The record side of the review saga (design 11.1). Review owns the clock and the votes;
 * this listener only moves the version's status when review says so.
 *
 * One transaction per event: mark the eventId processed, change the record, write any
 * follow-up event to the outbox. The Kafka offset is committed after that transaction,
 * so a crash in between means the event is read again and the processed_event row
 * makes the second read a no-op.
 */
@Component
class ReviewOutcomeListener {

    private static final Logger log = LoggerFactory.getLogger(ReviewOutcomeListener.class);
    private static final String CONSUMER = "record.review-outcomes";

    private final RecordRepository records;
    private final IncomingEvents incoming;
    private final OutboxWriter outbox;
    private final Clock clock;
    private final Duration resubmitCooldown;

    ReviewOutcomeListener(RecordRepository records, IncomingEvents incoming, OutboxWriter outbox, Clock clock,
                          @Value("${record.resubmit-cooldown}") Duration resubmitCooldown) {
        this.records = records;
        this.incoming = incoming;
        this.outbox = outbox;
        this.clock = clock;
        this.resubmitCooldown = resubmitCooldown;
    }

    @KafkaListener(topics = ReviewEvents.TOPIC)
    @Transactional
    void on(String message) {
        Envelope event = incoming.parse(message);
        if (!incoming.firstTime(event.eventId(), CONSUMER)) {
            log.debug("Skipping {} {}: already processed", event.eventType(), event.eventId());
            return;
        }
        Instant now = clock.instant();
        switch (event.eventType()) {
            case "ReviewCaseOpened" -> {
                ReviewCaseOpened opened = incoming.payload(event, ReviewCaseOpened.class);
                if (ReviewEvents.isRecordCase(opened.caseType())) {
                    records.findWithVersionsById(opened.subjectId()).ifPresent(r -> r.reviewOpened(opened.caseId(), now));
                }
            }
            case "ReviewStarted" -> {
                ReviewStarted started = incoming.payload(event, ReviewStarted.class);
                if (ReviewEvents.isRecordCase(started.caseType())) {
                    records.findWithVersionsById(started.subjectId()).ifPresent(r -> r.reviewStarted(now));
                }
            }
            case "RecordAccepted" -> {
                RecordDecision accepted = incoming.payload(event, RecordDecision.class);
                records.findWithVersionsById(accepted.recordId())
                        .ifPresent(record -> record.accept(accepted.versionId(), now).ifPresent(version ->
                                outbox.append(record.getId(), new RecordPublished(record.getId(), version.getId(),
                                        record.getType(), version.getTitle(), version.getSummary(), record.getAuthorId()),
                                        event.correlationId(), event.eventId())));
            }
            case "RecordRejectedByTimeout" -> {
                RecordDecision rejected = incoming.payload(event, RecordDecision.class);
                records.findWithVersionsById(rejected.recordId())
                        .ifPresent(record -> record.unaccept(rejected.versionId(), resubmitCooldown, now).ifPresent(version ->
                                outbox.append(record.getId(), new RecordUnaccepted(record.getId(), version.getId(),
                                        record.getAuthorId(), record.getResubmitAfter()),
                                        event.correlationId(), event.eventId())));
            }
            default -> {
                // Other review events (authors, adoptions, comments...) are for other services.
            }
        }
    }
}
