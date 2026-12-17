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
        return roles.contains("ADMIN");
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
