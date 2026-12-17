-- Same outbox and processed_event tables as identity-service: every service owns its own copy.

-- Events are inserted in the SAME transaction as the case change; a relay publishes them.
CREATE TABLE outbox_event (
    id             BINARY(16)   NOT NULL,      -- equals the envelope's eventId
    aggregate_type VARCHAR(64)  NOT NULL,
    aggregate_id   BINARY(16)   NOT NULL,      -- Kafka key (the subject, e.g. recordId)
    event_type     VARCHAR(128) NOT NULL,
    topic          VARCHAR(128) NOT NULL,
    payload        JSON         NOT NULL,      -- the full envelope
    created_at     DATETIME(6)  NOT NULL,
    published_at   DATETIME(6)  NULL,
    attempts       INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    INDEX idx_outbox_unpublished (published_at, created_at)
);

-- Kafka can deliver an event twice. A listener records each eventId here in the same
-- transaction as its change; if the id is already there, the event is skipped.
CREATE TABLE processed_event (
    event_id     BINARY(16)  NOT NULL,
    consumer     VARCHAR(64) NOT NULL,
    processed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (event_id, consumer)
);
