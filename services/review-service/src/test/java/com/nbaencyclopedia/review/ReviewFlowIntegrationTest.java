package com.nbaencyclopedia.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.nbaencyclopedia.review.cases.ReviewEngine;

import tools.jackson.databind.json.JsonMapper;

/**
 * The review service end to end with real MySQL and Kafka. The test plays record-service
 * and identity-service by sending their events, then votes through the API.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReviewFlowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired ReviewEngine engine;

    @AfterEach
    void restoreCapacity() {
        jdbc.update("UPDATE review_policy SET in_review_capacity = 20");
    }

    @Test
    void fiveApprovalsAcceptTheRecord() throws Exception {
        List<UUID> admins = appointAdmins(5);
        UUID recordId = UUID.randomUUID();
        UUID versionId = submitRecord(recordId, false);
        UUID caseId = awaitCase(recordId, "IN_REVIEW");

        // ReviewCaseOpened then ReviewStarted, keyed by the record, in the saga of the submission.
        assertThat(eventTypes(recordId)).containsExactly("ReviewCaseOpened", "ReviewStarted");

        // Voting twice (double click, retry) counts once.
        vote(caseId, admins.get(0)).andExpect(jsonPath("$.approvals").value(1));
        vote(caseId, admins.get(0)).andExpect(status().isOk()).andExpect(jsonPath("$.approvals").value(1));

        for (int i = 1; i < 4; i++) {
            vote(caseId, admins.get(i)).andExpect(jsonPath("$.state").value("IN_REVIEW"));
        }
        vote(caseId, admins.get(4))
                .andExpect(jsonPath("$.state").value("SUCCEEDED"))
                .andExpect(jsonPath("$.outcome").value("ACCEPTED"))
                .andExpect(jsonPath("$.decidedBy").value("QUORUM"))
                .andExpect(jsonPath("$.votes.length()").value(5));

        Map<String, Object> accepted = payload(recordId, "RecordAccepted");
        assertThat(accepted).containsEntry("versionId", versionId.toString()).containsEntry("approvals", 5);
        await().atMost(Duration.ofSeconds(15)).until(() -> allPublished(recordId));

        // A late 6th vote is refused: the case is closed.
        UUID sixth = appointAdmins(1).get(0);
        vote(caseId, sixth).andExpect(status().isConflict());
    }

    @Test
    void onlyCurrentAdminsCanVote() throws Exception {
        UUID recordId = UUID.randomUUID();
        submitRecord(recordId, false);
        UUID caseId = awaitCase(recordId, "IN_REVIEW");

        // A token that says ADMIN is not enough: review's admin_member table must agree.
        vote(caseId, UUID.randomUUID()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Not an active admin"));

        // An author appointed admin after submitting can't vote on their own record.
        UUID formerAuthor = appointAdmins(1).get(0);
        UUID ownRecord = UUID.randomUUID();
        submitRecord(ownRecord, false, formerAuthor);
        vote(awaitCase(ownRecord, "IN_REVIEW"), formerAuthor).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Can't vote on your own submission"));

        // Readers can't reach the queues at all.
        mvc.perform(get("/cases").with(user(UUID.randomUUID(), "READER"))).andExpect(status().isForbidden());

        // A revoked admin is refused even while their token still says ADMIN.
        UUID admin = appointAdmins(1).get(0);
        sendIdentityEvent("RoleRevoked", admin);
        await().atMost(Duration.ofSeconds(15)).until(() -> !isActiveAdmin(admin));
        vote(caseId, admin).andExpect(status().isForbidden());
    }

    @Test
    void theClockUnacceptsCasesWithoutEnoughApprovals() throws Exception {
        UUID admin = appointAdmins(1).get(0);
        UUID recordId = UUID.randomUUID();
        submitRecord(recordId, false);
        UUID caseId = awaitCase(recordId, "IN_REVIEW");
        vote(caseId, admin);

        // Run the clock 8 days from now: past the 1-week window.
        engine.expireOverdue(Instant.now().plus(Duration.ofDays(8)));

        mvc.perform(get("/cases/" + caseId).with(user(admin, "ADMIN")))
                .andExpect(jsonPath("$.state").value("TIMED_OUT"))
                .andExpect(jsonPath("$.outcome").value("UNACCEPTED"));
        assertThat(payload(recordId, "RecordRejectedByTimeout"))
                .containsEntry("decidedBy", "TIMEOUT").containsEntry("approvals", 1);

        // The clock running again finds nothing to do: timeouts happen once.
        assertThat(engine.expireOverdue(Instant.now().plus(Duration.ofDays(9)))).isZero();
        assertThat(eventTypes(recordId)).filteredOn("RecordRejectedByTimeout"::equals).hasSize(1);
    }

    @Test
    void queueRespectsCapacityAndOverrideFreesASlot() throws Exception {
        jdbc.update("UPDATE review_policy SET in_review_capacity = 1 WHERE case_type = 'RECORD_EDIT'");
        jdbc.update("UPDATE review_case SET state = 'CANCELLED' WHERE case_type = 'RECORD_EDIT' AND state IN ('PENDING','IN_REVIEW')");
        UUID superAdmin = UUID.randomUUID();

        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        submitRecord(first, true);
        UUID firstCase = awaitCase(first, "IN_REVIEW");
        submitRecord(second, true);
        UUID secondCase = awaitCase(second, "PENDING");   // queued: capacity is 1

        mvc.perform(post("/cases/" + firstCase + "/override").with(user(superAdmin, "ADMIN", "SUPER_ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"ACCEPTED\",\"reason\":\"Fewer than 5 admins\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OVERRIDDEN"))
                .andExpect(jsonPath("$.decidedBy").value("OVERRIDE"));
        assertThat(eventTypes(first)).contains("RecordAccepted", "ReviewOverridden");

        // The slot it freed goes to the next case in the queue.
        assertThat(caseState(secondCase)).isEqualTo("IN_REVIEW");

        // Repeating the same override is harmless; changing a decided case is refused.
        mvc.perform(post("/cases/" + firstCase + "/override").with(user(superAdmin, "ADMIN", "SUPER_ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\":\"ACCEPTED\",\"reason\":\"again\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/cases/" + firstCase + "/override").with(user(superAdmin, "ADMIN", "SUPER_ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\":\"UNACCEPTED\",\"reason\":\"no\"}"))
                .andExpect(status().isConflict());

        // Plain admins can't override.
        mvc.perform(post("/cases/" + secondCase + "/override").with(user(UUID.randomUUID(), "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"outcome\":\"ACCEPTED\",\"reason\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    // ---- helpers ----

    private List<UUID> appointAdmins(int count) throws Exception {
        List<UUID> admins = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            UUID admin = UUID.randomUUID();
            sendIdentityEvent("RoleGranted", admin);
            admins.add(admin);
        }
        await().atMost(Duration.ofSeconds(15)).until(() -> admins.stream().allMatch(this::isActiveAdmin));
        return admins;
    }

    private UUID submitRecord(UUID recordId, boolean isEdit) throws Exception {
        return submitRecord(recordId, isEdit, UUID.randomUUID());
    }

    private UUID submitRecord(UUID recordId, boolean isEdit, UUID authorId) throws Exception {
        UUID versionId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recordId", recordId);
        payload.put("versionId", versionId);
        payload.put("isEdit", isEdit);
        payload.put("authorId", authorId);
        payload.put("keepPreviousVisible", true);
        payload.put("title", "LeBron James");
        payload.put("type", "PLAYER");
        send("record.events.v1", recordId, "RecordSubmitted", "Record", payload);
        return versionId;
    }

    private void sendIdentityEvent(String type, UUID userId) throws Exception {
        send("identity.events.v1", userId, type, "User", Map.of("userId", userId, "role", "ADMIN"));
    }

    private void send(String topic, UUID key, String type, String aggregateType, Map<String, Object> payload) throws Exception {
        UUID eventId = UUID.randomUUID();
        String envelope = json.writeValueAsString(Map.of(
                "eventId", eventId, "eventType", type, "eventVersion", 1, "occurredAt", Instant.now().toString(),
                "producer", "test", "aggregateType", aggregateType, "aggregateId", key,
                "correlationId", eventId, "payload", payload));
        kafka.send(topic, key.toString(), envelope).get();
    }

    private org.springframework.test.web.servlet.ResultActions vote(UUID caseId, UUID adminId) throws Exception {
        return mvc.perform(post("/cases/" + caseId + "/votes").with(user(adminId, "ADMIN"))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"comment\":\"Well sourced\"}"));
    }

    private UUID awaitCase(UUID subjectId, String state) {
        await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject(
                "SELECT COUNT(*) FROM review_case WHERE subject_id = UUID_TO_BIN(?) AND state = ?",
                Integer.class, subjectId.toString(), state) == 1);
        return UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM review_case WHERE subject_id = UUID_TO_BIN(?)", String.class, subjectId.toString()));
    }

    private String caseState(UUID caseId) {
        return jdbc.queryForObject("SELECT state FROM review_case WHERE id = UUID_TO_BIN(?)", String.class, caseId.toString());
    }

    private boolean isActiveAdmin(UUID adminId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM admin_member WHERE admin_id = UUID_TO_BIN(?) AND active",
                Integer.class, adminId.toString()) == 1;
    }

    private List<String> eventTypes(UUID subjectId) {
        return jdbc.queryForList("SELECT event_type FROM outbox_event WHERE aggregate_id = UUID_TO_BIN(?) "
                + "ORDER BY created_at, id", String.class, subjectId.toString());
    }

    private boolean allPublished(UUID subjectId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = UUID_TO_BIN(?) "
                + "AND published_at IS NULL", Integer.class, subjectId.toString()) == 0;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payload(UUID subjectId, String type) {
        String envelope = jdbc.queryForObject("SELECT payload FROM outbox_event WHERE aggregate_id = UUID_TO_BIN(?) "
                + "AND event_type = ?", String.class, subjectId.toString(), type);
        return (Map<String, Object>) json.readValue(envelope, Map.class).get("payload");
    }

    /** A token like identity-service issues: sub = userId, roles, account_status. */
    private static RequestPostProcessor user(UUID userId, String... roles) {
        return jwt()
                .jwt(token -> token.subject(userId.toString())
                        .claim("roles", List.of(roles))
                        .claim("account_status", "ACTIVE"))
                .authorities(Arrays.stream(roles).<GrantedAuthority>map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }
}
