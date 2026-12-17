package com.nbaencyclopedia.record.records;

import java.net.URI;
import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Business errors, rendered as RFC 9457 Problem Details. */
public final class RecordProblems {

    private RecordProblems() {}

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(URI.create("https://nba-encyclopedia.local/problems/" + type));
        body.setTitle(title);
        return new ErrorResponseException(status, body, null);
    }

    public static ErrorResponseException notFound() {
        return problem(HttpStatus.NOT_FOUND, "record-not-found", "Record not found", "No record has this id.");
    }

    public static ErrorResponseException notOwner() {
        return problem(HttpStatus.FORBIDDEN, "not-record-owner", "Not your record",
                "Only the record's author can edit it.");
    }

    public static ErrorResponseException reviewInProgress() {
        return problem(HttpStatus.CONFLICT, "review-in-progress", "Review in progress",
                "This record has a version waiting for or in review. Edit it again after the review ends.");
    }

    public static ErrorResponseException draftsArePrivate() {
        return problem(HttpStatus.FORBIDDEN, "drafts-are-private", "Drafts are private",
                "Only the author and admins can list drafts.");
    }

    public static ErrorResponseException nothingToSubmit() {
        return problem(HttpStatus.CONFLICT, "nothing-to-submit", "Nothing to submit",
                "This record has no draft. Save a draft first, then submit it.");
    }

    public static ErrorResponseException resubmitTooEarly(Instant resubmitAfter) {
        ErrorResponseException e = problem(HttpStatus.CONFLICT, "resubmit-too-early", "Too early to resubmit",
                "This record was not accepted. It can be submitted again after " + resubmitAfter + ".");
        e.getBody().setProperty("resubmitAfter", resubmitAfter.toString());
        return e;
    }
}
