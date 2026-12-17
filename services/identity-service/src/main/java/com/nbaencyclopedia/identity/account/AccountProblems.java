package com.nbaencyclopedia.identity.account;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Business errors. ErrorResponseException is rendered by Spring as an RFC 9457
 * Problem Details body: {"type", "title", "status", "detail"}.
 */
public final class AccountProblems {

    private AccountProblems() {}

    private static ErrorResponseException problem(HttpStatus status, String type, String title, String detail) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(URI.create("https://nba-encyclopedia.local/problems/" + type));
        body.setTitle(title);
        return new ErrorResponseException(status, body, null);
    }

    public static ErrorResponseException emailTaken() {
        return problem(HttpStatus.CONFLICT, "email-taken", "Email already registered",
                "An account with this email already exists.");
    }

    public static ErrorResponseException usernameTaken() {
        return problem(HttpStatus.CONFLICT, "username-taken", "Username already taken",
                "Another account already uses this username.");
    }

    public static ErrorResponseException invalidVerificationToken() {
        return problem(HttpStatus.BAD_REQUEST, "invalid-verification-token", "Invalid verification link",
                "This verification link is invalid, already used or expired. Request a new one.");
    }

    public static ErrorResponseException userNotFound() {
        return problem(HttpStatus.NOT_FOUND, "user-not-found", "User not found", "No user has this id.");
    }

    public static ErrorResponseException roleNotAssignable(Role role) {
        return problem(HttpStatus.BAD_REQUEST, "role-not-assignable", "Role not assignable",
                role + " cannot be granted or revoked through this endpoint.");
    }
}
