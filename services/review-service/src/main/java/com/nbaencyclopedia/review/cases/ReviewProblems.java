package com.nbaencyclopedia.review.cases;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Business errors, rendered as RFC 9457 Problem Details. */
public final class ReviewProblems {

    private ReviewProblems() {}

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(URI.create("https://nba-encyclopedia.local/problems/" + type));
        body.setTitle(title);
        return new ErrorResponseException(status, body, null);
    }

    public static ErrorResponseException caseNotFound() {
        return problem(HttpStatus.NOT_FOUND, "case-not-found", "Case not found", "No review case has this id.");
    }

    public static ErrorResponseException notAnActiveAdmin() {
        return problem(HttpStatus.FORBIDDEN, "not-an-active-admin", "Not an active admin",
                "Only current admins can vote. If you were just appointed, try again in a moment.");
    }

    public static ErrorResponseException ownSubmission() {
        return problem(HttpStatus.FORBIDDEN, "own-submission", "Can't vote on your own submission",
                "This case is about something you submitted. Other admins decide it.");
    }

    public static ErrorResponseException notOpenForVotes(CaseState state) {
        return problem(HttpStatus.CONFLICT, "case-not-open-for-votes", "Case not open for votes",
                "Votes are only accepted while a case is IN_REVIEW. This case is " + state + ".");
    }

    public static ErrorResponseException alreadyDecided(CaseState state) {
        return problem(HttpStatus.CONFLICT, "case-already-decided", "Case already decided",
                "This case is " + state + ". Only open cases can be overridden.");
    }
}
