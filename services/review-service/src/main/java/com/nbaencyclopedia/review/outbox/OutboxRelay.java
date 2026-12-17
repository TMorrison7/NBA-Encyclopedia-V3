package com.nbaencyclopedia.review.outbox;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Same relay as identity-service (each service keeps its own copy for now).
 *
 * Polls outbox_event and publishes unpublished rows to Kafka, oldest first.
 *
 * FOR UPDATE SKIP LOCKED lets several instances of this service run the relay at once:
 * each locks a different batch of rows, so no row is sent twice by two instances.
 *
 * Delivery is at-least-once: if we crash after Kafka acknowledged but before
 * published_at is saved, the row is sent again. Consumers dedupe on eventId.
 */
@Component
class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int batchSize;
    private final Duration keepPublishedFor;

    OutboxRelay(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
                Clock clock,
                @Value("${review.outbox.batch-size}") int batchSize,
                @Value("${review.outbox.keep-published-for}") Duration keepPublishedFor) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.tx = tx;
        this.clock = clock;
        this.batchSize = batchSize;
        this.keepPublishedFor = keepPublishedFor;
    }

    @Scheduled(fixedDelayString = "${review.outbox.relay-interval}")
    void publishPending() {
        tx.executeWithoutResult(status -> {
            List<Row> rows = jdbc.query("""
                    SELECT BIN_TO_UUID(id) AS id, BIN_TO_UUID(aggregate_id) AS aggregate_id, topic, payload
                    FROM outbox_event
                    WHERE published_at IS NULL
                    ORDER BY created_at
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                    """,
                    (rs, i) -> new Row(rs.getString("id"), rs.getString("aggregate_id"),
                            rs.getString("topic"), rs.getString("payload")),
                    batchSize);

            for (Row row : rows) {
                try {
                    // Key = aggregateId, so every event for one subject lands on one partition, in order.
                    kafka.send(row.topic(), row.aggregateId(), row.payload()).get(10, TimeUnit.SECONDS);
                    jdbc.update("UPDATE outbox_event SET published_at = ?, attempts = attempts + 1 WHERE id = UUID_TO_BIN(?)",
                            Timestamp.from(clock.instant()), row.id());
                } catch (Exception e) {
                    // Stop the batch so later events for the same subject can't overtake this one.
                    jdbc.update("UPDATE outbox_event SET attempts = attempts + 1 WHERE id = UUID_TO_BIN(?)", row.id());
                    log.warn("Outbox publish failed for event {}, will retry: {}", row.id(), e.getMessage());
                    if (e instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }
            }
        });
    }

    /** Published rows are only kept for a while, for debugging. */
    @Scheduled(cron = "0 0 3 * * *", zone = "UTC")
    void deleteOldPublished() {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(keepPublishedFor));
        int deleted = jdbc.update("DELETE FROM outbox_event WHERE published_at IS NOT NULL AND published_at < ?", cutoff);
        if (deleted > 0) {
            log.info("Deleted {} published outbox rows", deleted);
        }
    }

    private record Row(String id, String aggregateId, String topic, String payload) {}
}
