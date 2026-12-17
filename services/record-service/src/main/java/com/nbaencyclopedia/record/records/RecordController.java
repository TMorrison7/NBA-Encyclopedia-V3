package com.nbaencyclopedia.record.records;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.nbaencyclopedia.record.security.CurrentUser;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
class RecordController {

    private final RecordService recordService;
    private final JsonMapper json;

    RecordController(RecordService recordService, JsonMapper json) {
        this.recordService = recordService;
        this.json = json;
    }

    // ---- request and response bodies ----

    record CreateRecordRequest(
            @NotNull RecordType type,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 1000) String summary,
            @NotNull JsonNode body) {}

    record SaveDraftRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 1000) String summary,
            @NotNull JsonNode body) {}

    /** keepPreviousVisible only matters for edits: false hides the live version until the review ends. */
    record SubmitRequest(boolean keepPreviousVisible) {}

    record VersionView(UUID versionId, int number, VersionStatus status, String title, String summary,
                       JsonNode body, Instant updatedAt) {}

    record RecordView(UUID recordId, RecordType type, UUID authorId, Ownership ownership, VersionView version) {}

    // ---- authors: create and edit their own drafts ----

    @PostMapping("/records")
    @PreAuthorize("hasRole('AUTHOR')")
    ResponseEntity<RecordView> create(@Valid @RequestBody CreateRecordRequest request, @AuthenticationPrincipal Jwt jwt) {
        Record record = recordService.createDraft(CurrentUser.from(jwt), request.type(),
                new RecordVersion.Content(request.title(), request.summary(), request.body().toString()));
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(record.getId()).toUri();
        return ResponseEntity.created(location).body(view(record, record.currentDraft().orElseThrow()));
    }

    @PutMapping("/records/{id}/draft")
    @PreAuthorize("hasRole('AUTHOR')")
    RecordView saveDraft(@PathVariable UUID id, @Valid @RequestBody SaveDraftRequest request, @AuthenticationPrincipal Jwt jwt) {
        Record record = recordService.saveDraft(CurrentUser.from(jwt), id,
                new RecordVersion.Content(request.title(), request.summary(), request.body().toString()));
        return view(record, record.currentDraft().orElseThrow());
    }

    /** Sends the draft to review. 202: accepted for processing; the outcome arrives later. */
    @PostMapping("/records/{id}/submit")
    @PreAuthorize("hasRole('AUTHOR')")
    ResponseEntity<RecordView> submit(@PathVariable UUID id, @RequestBody(required = false) SubmitRequest request,
                                      @AuthenticationPrincipal Jwt jwt) {
        boolean keepPreviousVisible = request == null || request.keepPreviousVisible();
        Record record = recordService.submit(CurrentUser.from(jwt), id, keepPreviousVisible);
        return ResponseEntity.accepted().body(view(record, record.underReview().orElseThrow()));
    }

    // ---- reading ----

    /** Public: the live (accepted) version only. */
    @GetMapping("/records/{id}")
    RecordView get(@PathVariable UUID id) {
        Record record = recordService.getPublic(id);
        return view(record, record.liveVersion().orElseThrow());
    }

    /** GET /records?authorId=...              the author's published records (anyone)
     *  GET /records?authorId=...&status=DRAFT    work in progress with that status (the author or an admin) */
    @GetMapping("/records")
    List<RecordView> listByAuthor(@RequestParam UUID authorId,
                                  @RequestParam(required = false) VersionStatus status,
                                  @AuthenticationPrincipal Jwt jwt) {
        CurrentUser viewer = jwt == null ? null : CurrentUser.from(jwt);
        return recordService.listByAuthor(authorId, status, viewer).stream()
                .map(r -> view(r, status == null ? r.liveVersion().orElseThrow() : r.latestWithStatus(status).orElseThrow()))
                .toList();
    }

    private RecordView view(Record record, RecordVersion version) {
        return new RecordView(record.getId(), record.getType(), record.getAuthorId(), record.getOwnership(),
                new VersionView(version.getId(), version.getNumber(), version.getStatus(), version.getTitle(),
                        version.getSummary(), json.readTree(version.getBodyJson()), version.getUpdatedAt()));
    }
}
