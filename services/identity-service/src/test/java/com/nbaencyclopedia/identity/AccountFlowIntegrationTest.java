package com.nbaencyclopedia.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.nbaencyclopedia.identity.events.IdentityEvents;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The whole slice end to end: HTTP in, MySQL rows, outbox relay, Kafka messages out. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "identity.super-admin-email=owner@example.com")
class AccountFlowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired KafkaConnectionDetails kafka;
    @Autowired UserDetailsService userDetails;

    @Test
    void signupStoresBcryptHashAndPublishesEventsThroughTheOutbox() throws Exception {
        String body = signUp("Fan@Example.com");
        UUID userId = UUID.fromString(json.readTree(body).get("userId").asString());

        // Email is normalised and the password is never stored in plain text.
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT email, password_hash, status FROM user_account WHERE id = UUID_TO_BIN(?)", userId.toString());
        assertThat(row.get("email")).isEqualTo("fan@example.com");
        assertThat((String) row.get("password_hash")).startsWith("{bcrypt}$2");
        assertThat(row.get("status")).isEqualTo("PENDING_VERIFICATION");

        // The relay publishes both events, keyed by userId, in the order they were written.
        List<ConsumerRecord<String, String>> records = readUserEvents(userId, 2);
        JsonNode registered = json.readTree(records.get(0).value());
        JsonNode verification = json.readTree(records.get(1).value());
        assertThat(registered.get("eventType").asString()).isEqualTo("UserRegistered");
        assertThat(registered.get("payload").get("email").asString()).isEqualTo("fan@example.com");
        assertThat(registered.get("payload").get("username").asString()).isEqualTo("Fan");
        assertThat(verification.get("eventType").asString()).isEqualTo("EmailVerificationRequested");
        // Same saga: the second event points back at the first.
        assertThat(verification.get("correlationId")).isEqualTo(registered.get("eventId"));
        assertThat(verification.get("causationId")).isEqualTo(registered.get("eventId"));
    }

    @Test
    void verificationLinkActivatesTheAccountOnlyOnce() throws Exception {
        UUID userId = UUID.fromString(json.readTree(signUp("reader@example.com")).get("userId").asString());
        String token = verificationTokenFor(userId);

        mvc.perform(post("/users/verify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // A used link is rejected with a Problem Details body.
        mvc.perform(post("/users/verify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid verification link"));
    }

    @Test
    void ownerEmailBecomesSuperAdminOnVerification() throws Exception {
        UUID userId = UUID.fromString(json.readTree(signUp("owner@example.com")).get("userId").asString());
        mvc.perform(post("/users/verify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + verificationTokenFor(userId) + "\"}"))
                .andExpect(status().isOk());

        List<String> roles = jdbc.queryForList(
                "SELECT role FROM user_role WHERE user_id = UUID_TO_BIN(?) ORDER BY role", String.class, userId.toString());
        assertThat(roles).containsExactly("ADMIN", "READER", "SUPER_ADMIN");
    }

    @Test
    void duplicateEmailAndBadInputAreProblemDetails() throws Exception {
        signUp("dupe@example.com");
        mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON)
                        .content(signupJson("other_name", "DUPE@example.com")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Email already registered"));

        mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"short\",\"dateOfBirth\":\"2999-01-01\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void usernamesAreUniqueIgnoringCase() throws Exception {
        mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content(signupJson("KobeFan", "kobe1@example.com")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("KobeFan"));
        mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content(signupJson("kobefan", "kobe2@example.com")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Username already taken"));
        mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content(signupJson("no spaces!", "kobe3@example.com")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void loginAcceptsUsernameOrEmailButAlwaysSignsInAsTheEmail() throws Exception {
        signUp("dual_login@example.com");
        assertThat(userDetails.loadUserByUsername("DUAL_LOGIN").getUsername()).isEqualTo("dual_login@example.com");
        assertThat(userDetails.loadUserByUsername("Dual_Login@Example.com").getUsername()).isEqualTo("dual_login@example.com");
    }

    @Test
    void onlySuperAdminCanAppointAdmins() throws Exception {
        UUID userId = UUID.fromString(json.readTree(signUp("future-admin@example.com")).get("userId").asString());
        String path = "/admin/users/" + userId + "/roles/ADMIN";

        mvc.perform(put(path)).andExpect(status().isUnauthorized());
        mvc.perform(put(path).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(jwt()
                        .jwt(token -> token.subject(UUID.randomUUID().toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))))
                .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_role WHERE user_id = UUID_TO_BIN(?) AND role = 'ADMIN'",
                Integer.class, userId.toString())).isEqualTo(1);
    }

    // ---- helpers ----

    private String signUp(String email) throws Exception {
        return mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content(signupJson(email)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    /** Username defaults to the email part before "@", with dashes swapped for underscores. */
    private static String signupJson(String email) {
        return signupJson(email.substring(0, email.indexOf('@')).replace('-', '_'), email);
    }

    private static String signupJson(String username, String email) {
        return "{\"username\":\"" + username + "\",\"email\":\"" + email
                + "\",\"password\":\"correct-horse-battery\",\"dateOfBirth\":\"1999-04-12\"}";
    }

    /** The raw token only exists in the email link, which travels in the EmailVerificationRequested event. */
    private String verificationTokenFor(UUID userId) {
        String payload = jdbc.queryForObject("""
                SELECT payload FROM outbox_event
                WHERE aggregate_id = UUID_TO_BIN(?) AND event_type = 'EmailVerificationRequested'
                ORDER BY created_at DESC LIMIT 1
                """, String.class, userId.toString());
        String url = json.readTree(payload).get("payload").get("verificationUrl").asString();
        return url.substring(url.indexOf("token=") + "token=".length());
    }

    private List<ConsumerRecord<String, String>> readUserEvents(UUID userId, int expected) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(IdentityEvents.TOPIC));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(record -> {
                    if (record.key().equals(userId.toString())) {
                        found.add(record);
                    }
                });
                return found.size() >= expected;
            });
        }
        return found;
    }
}
