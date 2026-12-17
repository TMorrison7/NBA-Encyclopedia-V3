package com.nbaencyclopedia.record.security;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.ErrorResponseException;

/**
 * Who is calling, read from the JWT claims identity-service put there.
 * Roles answer "may this kind of user do this?"; ownership ("is it MY record?")
 * is checked in the service by comparing userId with the record's author_id.
 */
public record CurrentUser(UUID userId, List<String> roles, String accountStatus) {

    public static CurrentUser from(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return new CurrentUser(UUID.fromString(jwt.getSubject()),
                roles == null ? List.of() : roles,
                jwt.getClaimAsString("account_status"));
    }

    public boolean isAdmin() {
        return roles.contains("ADMIN") || roles.contains("SUPER_ADMIN");
    }

    /**
     * Admins judge records, so they don't write them (Tre', 2026-12-17). This holds even
     * for a user who is also an AUTHOR: the admin role wins. Checked on every write, so
     * an author appointed admin can no longer edit or submit their old drafts either.
     */
    public CurrentUser requireNotAdmin() {
        if (isAdmin()) {
            ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                    "Admins review records, so they can't create, edit or submit them.");
            body.setTitle("Admins can't write records");
            throw new ErrorResponseException(HttpStatus.FORBIDDEN, body, null);
        }
        return this;
    }

    /** Suspended or pending-deletion users can read but not write. */
    public CurrentUser requireActive() {
        if (!"ACTIVE".equals(accountStatus)) {
            ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN,
                    "Your account is " + accountStatus + ", so you can read but not make changes.");
            body.setTitle("Account cannot make changes");
            throw new ErrorResponseException(HttpStatus.FORBIDDEN, body, null);
        }
        return this;
    }
}
