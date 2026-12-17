package com.nbaencyclopedia.review.events;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The payloads of other services' events that review reacts to, written from their
 * JSON schemas in contracts/. Unknown fields are ignored so producers can add fields.
 */
public final class IncomingPayloads {

    private IncomingPayloads() {}

    public static final String RECORD_TOPIC = "record.events.v1";
    public static final String IDENTITY_TOPIC = "identity.events.v1";

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RecordSubmitted(UUID recordId, UUID versionId, boolean isEdit, UUID authorId,
                                  boolean keepPreviousVisible, String title, String type) {}

    /** RoleGranted and RoleRevoked share this shape. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RoleChanged(UUID userId, String role, UUID by) {}
}
