package com.nbaencyclopedia.identity.outbox;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.identity.config.Ids;
import com.nbaencyclopedia.identity.events.IdentityEvents;
import com.nbaencyclopedia.identity.events.IdentityEvents.IdentityEvent;

import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an event into outbox_event. MANDATORY propagation means it refuses to run
 * outside a transaction: the event row must commit or roll back together with the
 * business change that caused it. That is the whole point of the outbox.
 */
@Component
public class OutboxWriter {

    static final String PRODUCER = "identity-service";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    OutboxWriter(JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** Starts a new saga: the event is its own correlation id. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(UUID userId, IdentityEvent payload) {
        return append(userId, payload, null, null);
    }

    /** Continues a saga started by another event. */
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID append(UUID userId, IdentityEvent payload, UUID correlationId, UUID causationId) {
        UUID eventId = Ids.newId();
        Instant now = clock.instant();
        EventEnvelope envelope = new EventEnvelope(
                eventId,
                payload.eventType(),
                payload.eventVersion(),
                now,
                PRODUCER,
                IdentityEvents.AGGREGATE_USER,
                userId,
                correlationId != null ? correlationId : eventId,
                causationId,
                payload);

        jdbc.update("""
                INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, topic, payload, created_at)
                VALUES (UUID_TO_BIN(?), ?, UUID_TO_BIN(?), ?, ?, ?, ?)
                """,
                eventId.toString(),
                IdentityEvents.AGGREGATE_USER,
                userId.toString(),
                payload.eventType(),
                IdentityEvents.TOPIC,
                json.writeValueAsString(envelope),
                Timestamp.from(now));
        return eventId;
    }
}
