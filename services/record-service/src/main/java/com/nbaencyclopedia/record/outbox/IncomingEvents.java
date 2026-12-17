package com.nbaencyclopedia.record.outbox;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reading events from other services, at most once per event. */
@Component
public class IncomingEvents {

    /** The envelope fields a consumer needs. The payload stays raw until we know its type. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Envelope(UUID eventId, String eventType, int eventVersion, UUID correlationId, JsonNode payload) {}

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    IncomingEvents(JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    public Envelope parse(String message) {
        return json.readValue(message, Envelope.class);
    }

    public <T> T payload(Envelope envelope, Class<T> type) {
        return json.treeToValue(envelope.payload(), type);
    }

    /**
     * Records that this consumer handled the event. Returns false if it already did,
     * in which case the caller skips it. Runs in the caller's transaction, so the mark
     * and the change commit together: either both happen or neither does.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstTime(UUID eventId, String consumer) {
        int inserted = jdbc.update(
                "INSERT IGNORE INTO processed_event (event_id, consumer, processed_at) VALUES (UUID_TO_BIN(?), ?, ?)",
                eventId.toString(), consumer, Timestamp.from(clock.instant()));
        return inserted == 1;
    }
}
