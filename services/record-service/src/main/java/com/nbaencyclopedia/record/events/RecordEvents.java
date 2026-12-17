package com.nbaencyclopedia.record.events;

import java.time.Instant;
import java.util.UUID;

import com.nbaencyclopedia.record.records.RecordType;

/**
 * Payloads this service publishes on record.events.v1. They mirror
 * contracts/schemas/record/*.v1.schema.json. Keep them in step when either changes.
 */
public final class RecordEvents {

    private RecordEvents() {}

    public static final String TOPIC = "record.events.v1";
    public static final String AGGREGATE_RECORD = "Record";

    public sealed interface RecordEvent {
        String eventType();

        default int eventVersion() {
            return 1;
        }
    }

    public record RecordSubmitted(UUID recordId, UUID versionId, boolean isEdit, UUID authorId,
                                  boolean keepPreviousVisible, String title, RecordType type) implements RecordEvent {
        public String eventType() { return "RecordSubmitted"; }
    }

    public record RecordPublished(UUID recordId, UUID versionId, RecordType type, String title, String summary,
                                  UUID authorId) implements RecordEvent {
        public String eventType() { return "RecordPublished"; }
    }

    public record RecordUnaccepted(UUID recordId, UUID versionId, UUID authorId, Instant resubmitAfter)
            implements RecordEvent {
        public String eventType() { return "RecordUnaccepted"; }
    }
}
