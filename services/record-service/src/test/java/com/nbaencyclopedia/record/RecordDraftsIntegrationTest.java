package com.nbaencyclopedia.record;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import tools.jackson.databind.json.JsonMapper;

/**
 * Real MySQL in Docker; tokens are faked with Spring Security's jwt() helper, which
 * builds an authenticated JWT with whatever claims and roles the test needs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RecordDraftsIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;

    private final UUID author = UUID.randomUUID();
    private final UUID otherAuthor = UUID.randomUUID();

    private static final String LEBRON = """
            {"type":"PLAYER","title":"LeBron James","summary":"Forward","body":{"position":"F","drafted":2003}}
            """;

    @Test
    void authorCreatesAndEditsOwnDraft() throws Exception {
        UUID id = create(author);

        mvc.perform(put("/records/" + id + "/draft").with(user(author, "ACTIVE", "READER", "AUTHOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"LeBron Raymone James\",\"body\":{\"position\":\"F\",\"drafted\":2003}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version.number").value(1))        // still the same draft
                .andExpect(jsonPath("$.version.title").value("LeBron Raymone James"))
                .andExpect(jsonPath("$.version.body.drafted").value(2003));
    }

    @Test
    void onlyAuthorsCanCreateAndOnlyTheOwnerCanEdit() throws Exception {
        mvc.perform(post("/records").with(user(author, "ACTIVE", "READER"))
                        .contentType(MediaType.APPLICATION_JSON).content(LEBRON))
                .andExpect(status().isForbidden());

        UUID id = create(author);
        mvc.perform(put("/records/" + id + "/draft").with(user(otherAuthor, "ACTIVE", "READER", "AUTHOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Hijack\",\"body\":{}}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Not your record"));

        mvc.perform(post("/records").contentType(MediaType.APPLICATION_JSON).content(LEBRON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminsCannotWriteRecordsEvenIfTheyAreAlsoAuthors() throws Exception {
        mvc.perform(post("/records").with(user(author, "ACTIVE", "READER", "AUTHOR", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(LEBRON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Admins can't write records"));

        // An author appointed admin later can't edit or submit their old draft either.
        UUID id = create(author);
        mvc.perform(put("/records/" + id + "/draft").with(user(author, "ACTIVE", "READER", "AUTHOR", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\",\"body\":{}}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/records/" + id + "/submit").with(user(author, "ACTIVE", "READER", "AUTHOR", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void suspendedAuthorsCannotWrite() throws Exception {
        mvc.perform(post("/records").with(user(author, "SUSPENDED", "READER", "AUTHOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(LEBRON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Account cannot make changes"));
    }

    @Test
    void draftsArePrivateAndOnlyAcceptedVersionsArePublic() throws Exception {
        UUID id = create(author);

        // Nobody sees an unaccepted record publicly, not even through the author listing.
        mvc.perform(get("/records/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/records").param("authorId", author.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        // Drafts: the author yes, an admin yes, a stranger no.
        mvc.perform(get("/records").param("authorId", author.toString()).param("status", "DRAFT")
                        .with(user(author, "ACTIVE", "READER", "AUTHOR")))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/records").param("authorId", author.toString()).param("status", "DRAFT")
                        .with(user(UUID.randomUUID(), "ACTIVE", "READER", "ADMIN")))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/records").param("authorId", author.toString()).param("status", "DRAFT"))
                .andExpect(status().isForbidden());

        // Shortcut: accept version 1 directly in the database (RecordReviewSagaIntegrationTest does it with events).
        jdbc.update("UPDATE record_version SET status = 'ACCEPTED' WHERE record_id = UUID_TO_BIN(?)", id.toString());
        jdbc.update("UPDATE record SET live_version_id = (SELECT id FROM record_version WHERE record_id = UUID_TO_BIN(?)) "
                + "WHERE id = UUID_TO_BIN(?)", id.toString(), id.toString());

        mvc.perform(get("/records/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version.title").value("LeBron James"));

        // Editing an accepted record starts version 2 as a new draft; version 1 stays live.
        mvc.perform(put("/records/" + id + "/draft").with(user(author, "ACTIVE", "READER", "AUTHOR"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"LeBron (edit)\",\"body\":{}}"))
                .andExpect(jsonPath("$.version.number").value(2))
                .andExpect(jsonPath("$.version.status").value("DRAFT"));
        mvc.perform(get("/records/" + id)).andExpect(jsonPath("$.version.title").value("LeBron James"));
    }

    // ---- helpers ----

    private UUID create(UUID authorId) throws Exception {
        String body = mvc.perform(post("/records").with(user(authorId, "ACTIVE", "READER", "AUTHOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(LEBRON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("recordId").asString());
    }

    /** A token like identity-service issues: sub = userId, roles, account_status. */
    static RequestPostProcessor user(UUID userId, String accountStatus, String... roles) {
        return jwt()
                .jwt(token -> token.subject(userId.toString())
                        .claim("roles", List.of(roles))
                        .claim("account_status", accountStatus))
                .authorities(java.util.Arrays.stream(roles).<GrantedAuthority>map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }
}
