package com.nbaencyclopedia.record;

import static com.nbaencyclopedia.record.RecordDraftsIntegrationTest.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.json.JsonMapper;

/**
 * The record side of the review saga, end to end through real Kafka: submit puts
 * RecordSubmitted in the outbox and the relay publishes it; the test then plays the
 * review service by sending its events, and checks the record reacts.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RecordReviewSagaIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired KafkaTemplate<String, String> kafka;

    private final UUID author = UUID.randomUUID();

    @Test
    void submittedRecordGoesLiveWhenReviewAcceptsIt() throws Exception {
        UUID id = create();
        UUID versionId = submit(id, true)
                .get("versionId");

        // The relay published RecordSubmitted to Kafka.
        await().atMost(Duration.ofSeconds(15)).until(() -> published(id, "RecordSubmitted"));
        Map<String, Object> submitted = payload(id, "RecordSubmitted");
        assertThat(submitted).containsEntry("isEdit", false).containsEntry("versionId", versionId.toString());

        // Still a draft in all but name: drafts can't change while it waits.
        mvc.perform(put("/records/" + id + "/draft").with(author())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\",\"body\":{}}"))
                .andExpect(status().isConflict());

        UUID caseId = UUID.randomUUID();
        sendReviewEvent(id, "ReviewCaseOpened", Map.of("caseId", caseId, "caseType", "RECORD_NEW", "subjectId", id));
        sendReviewEvent(id, "ReviewStarted", Map.of("caseId", caseId, "caseType", "RECORD_NEW", "subjectId", id,
                "deadlineAt", Instant.now().plus(Duration.ofDays(7)).toString()));
        await().atMost(Duration.ofSeconds(15)).until(() -> versionStatus(versionId).equals("IN_REVIEW"));

        UUID acceptedEventId = sendReviewEvent(id, "RecordAccepted", Map.of("caseId", caseId, "recordId", id,
                "versionId", versionId, "decidedBy", "QUORUM", "approvals", 5));
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                mvc.perform(get("/records/" + id)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.version.status").value("ACCEPTED")));
        await().atMost(Duration.ofSeconds(15)).until(() -> published(id, "RecordPublished"));

        // Kafka delivers at least once: the same event again changes nothing.
        resend(id, acceptedEventId, "RecordAccepted", Map.of("caseId", caseId, "recordId", id,
                "versionId", versionId, "decidedBy", "QUORUM", "approvals", 5));
        Thread.sleep(2000);
        assertThat(count(id, "RecordPublished")).isEqualTo(1);
    }

    @Test
    void hiddenEditComesBackWhenItIsNotAccepted() throws Exception {
        UUID id = create();
        UUID v1 = submit(id, true).get("versionId");
        UUID case1 = UUID.randomUUID();
        sendReviewEvent(id, "RecordAccepted", Map.of("caseId", case1, "recordId", id, "versionId", v1,
                "decidedBy", "OVERRIDE", "approvals", 0));
        await().atMost(Duration.ofSeconds(15)).until(() -> versionStatus(v1).equals("ACCEPTED"));

        // The author edits and chooses to hide the live version during review.
        mvc.perform(put("/records/" + id + "/draft").with(author())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"LeBron (edit)\",\"body\":{}}"))
                .andExpect(jsonPath("$.version.number").value(2));
        UUID v2 = submit(id, false).get("versionId");
        await().atMost(Duration.ofSeconds(15)).until(() -> published(id, "RecordSubmitted") && count(id, "RecordSubmitted") == 2);
        mvc.perform(get("/records/" + id)).andExpect(status().isNotFound());

        sendReviewEvent(id, "RecordRejectedByTimeout", Map.of("caseId", UUID.randomUUID(), "recordId", id,
                "versionId", v2, "decidedBy", "TIMEOUT", "approvals", 3));

        // Compensation: version 1 is public again, version 2 is UNACCEPTED.
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                mvc.perform(get("/records/" + id)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.version.number").value(1)));
        assertThat(versionStatus(v2)).isEqualTo("UNACCEPTED");
        await().atMost(Duration.ofSeconds(15)).until(() -> published(id, "RecordUnaccepted"));

        // The author can see it, and can't resubmit for 21 days.
        mvc.perform(get("/records").param("authorId", author.toString()).param("status", "UNACCEPTED").with(author()))
                .andExpect(jsonPath("$[0].version.number").value(2));
        mvc.perform(put("/records/" + id + "/draft").with(author())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"LeBron (fixed)\",\"body\":{}}"))
                .andExpect(status().isOk());
        mvc.perform(post("/records/" + id + "/submit").with(author()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Too early to resubmit"))
                .andExpect(jsonPath("$.resubmitAfter").exists());
    }

    @Test
    void onlyTheOwnerSubmitsAndOnlyADraft() throws Exception {
        UUID id = create();
        mvc.perform(post("/records/" + id + "/submit").with(user(UUID.randomUUID(), "ACTIVE", "READER", "AUTHOR")))
                .andExpect(status().isForbidden());
        submit(id, true);
        mvc.perform(post("/records/" + id + "/submit").with(author()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Review in progress"));
    }

    // ---- helpers ----

    private org.springframework.test.web.servlet.request.RequestPostProcessor author() {
        return user(author, "ACTIVE", "READER", "AUTHOR");
    }

    private UUID create() throws Exception {
        String body = mvc.perform(post("/records").with(author()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PLAYER\",\"title\":\"LeBron James\",\"body\":{\"position\":\"F\"}}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("recordId").asString());
    }

    private Map<String, UUID> submit(UUID id, boolean keepPreviousVisible) throws Exception {
        String body = mvc.perform(post("/records/" + id + "/submit").with(author())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keepPreviousVisible\":" + keepPreviousVisible + "}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.version.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return Map.of("versionId", UUID.fromString(json.readTree(body).get("version").get("versionId").asString()));
    }

    /** Plays the review service: an envelope on review.events.v1, keyed by the record. */
    private UUID sendReviewEvent(UUID recordId, String type, Map<String, Object> payload) throws Exception {
        UUID eventId = UUID.randomUUID();
        resend(recordId, eventId, type, payload);
        return eventId;
    }

    private void resend(UUID recordId, UUID eventId, String type, Map<String, Object> payload) throws Exception {
        String envelope = json.writeValueAsString(Map.of(
                "eventId", eventId, "eventType", type, "eventVersion", 1, "occurredAt", Instant.now().toString(),
                "producer", "review-service", "aggregateType", "Record", "aggregateId", recordId,
                "correlationId", eventId, "payload", payload));
        kafka.send("review.events.v1", recordId.toString(), envelope).get();
    }

    private boolean published(UUID recordId, String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = UUID_TO_BIN(?) "
                + "AND event_type = ? AND published_at IS NOT NULL", Integer.class, recordId.toString(), type) > 0;
    }

    private int count(UUID recordId, String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = UUID_TO_BIN(?) AND event_type = ?",
                Integer.class, recordId.toString(), type);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payload(UUID recordId, String type) {
        String envelope = jdbc.queryForObject("SELECT payload FROM outbox_event WHERE aggregate_id = UUID_TO_BIN(?) "
                + "AND event_type = ? ORDER BY created_at LIMIT 1", String.class, recordId.toString(), type);
        return (Map<String, Object>) json.readValue(envelope, Map.class).get("payload");
    }

    private String versionStatus(UUID versionId) {
        return jdbc.queryForObject("SELECT status FROM record_version WHERE id = UUID_TO_BIN(?)", String.class,
                versionId.toString());
    }
}
