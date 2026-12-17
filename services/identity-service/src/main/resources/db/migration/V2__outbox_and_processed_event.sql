-- Transactional outbox: events are inserted in the SAME transaction as the state change,
-- then a relay publishes them to Kafka. No dual writes.
CREATE TABLE outbox_event (
    id             BINARY(16)   NOT NULL,      -- equals the envelope's eventId
    aggregate_type VARCHAR(64)  NOT NULL,
    aggregate_id   BINARY(16)   NOT NULL,      -- Kafka key
    event_type     VARCHAR(128) NOT NULL,
    topic          VARCHAR(128) NOT NULL,
    payload        JSON         NOT NULL,      -- the full envelope
    created_at     DATETIME(6)  NOT NULL,
    published_at   DATETIME(6)  NULL,
    attempts       INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    INDEX idx_outbox_unpublished (published_at, created_at)
);

-- Idempotent consumers: a listener inserts the eventId here in its own transaction.
-- A duplicate key means the event was already handled, so it is skipped.
CREATE TABLE processed_event (
    event_id     BINARY(16)  NOT NULL,
    consumer     VARCHAR(64) NOT NULL,         -- listener name; one service can have several
    processed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (event_id, consumer)
);
