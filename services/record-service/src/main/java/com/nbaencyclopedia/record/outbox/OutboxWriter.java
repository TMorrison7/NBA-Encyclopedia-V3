package com.nbaencyclopedia.record.outbox;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.record.config.Ids;
import com.nbaencyclopedia.record.events.RecordEvents;
import com.nbaencyclopedia.record.events.RecordEvents.RecordEvent;

import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an event into outbox_event inside the caller's transaction (MANDATORY):
 * the event commits or rolls back together with the record change.
 */
@Component
public class OutboxWriter {

    static final String PRODUCER = "record-service";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    OutboxWriter(JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** Starts a saga (an API call caused it): the event is its own correlation id. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(UUID recordId, RecordEvent payload) {
        return append(recordId, payload, null, null);
    }

    /** Continues a saga: correlationId carries over, causationId is the event we reacted to. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(UUID recordId, RecordEvent payload, UUID correlationId, UUID causationId) {
        UUID eventId = Ids.newId();
        Instant now = clock.instant();
        EventEnvelope envelope = new EventEnvelope(eventId, payload.eventType(), payload.eventVersion(), now,
                PRODUCER, RecordEvents.AGGREGATE_RECORD, recordId,
                correlationId != null ? correlationId : eventId, causationId, payload);

        jdbc.update("""
                INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, topic, payload, created_at)
                VALUES (UUID_TO_BIN(?), ?, UUID_TO_BIN(?), ?, ?, ?, ?)
                """,
                eventId.toString(), RecordEvents.AGGREGATE_RECORD, recordId.toString(), payload.eventType(),
                RecordEvents.TOPIC, json.writeValueAsString(envelope), Timestamp.from(now));
        return eventId;
    }
}
