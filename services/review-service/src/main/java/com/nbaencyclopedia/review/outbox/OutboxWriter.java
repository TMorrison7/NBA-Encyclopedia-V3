package com.nbaencyclopedia.review.outbox;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.review.config.Ids;
import com.nbaencyclopedia.review.events.ReviewEvents;
import com.nbaencyclopedia.review.events.ReviewEvents.ReviewEvent;

import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an event into outbox_event inside the caller's transaction (MANDATORY).
 * Review events are keyed by the case's subject (for record cases, the recordId), so
 * every event about one record is on one partition, in order, for record-service.
 */
@Component
public class OutboxWriter {

    static final String PRODUCER = "review-service";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    OutboxWriter(JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** correlationId carries the saga along; causationId is the event (if any) that led here. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(String subjectType, UUID subjectId, ReviewEvent payload, UUID correlationId, UUID causationId) {
        UUID eventId = Ids.newId();
        Instant now = clock.instant();
        EventEnvelope envelope = new EventEnvelope(eventId, payload.eventType(), payload.eventVersion(), now,
                PRODUCER, subjectType, subjectId, correlationId != null ? correlationId : eventId, causationId, payload);

        jdbc.update("""
                INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, topic, payload, created_at)
                VALUES (UUID_TO_BIN(?), ?, UUID_TO_BIN(?), ?, ?, ?, ?)
                """,
                eventId.toString(), subjectType, subjectId.toString(), payload.eventType(), ReviewEvents.TOPIC,
                json.writeValueAsString(envelope), Timestamp.from(now));
        return eventId;
    }
}
