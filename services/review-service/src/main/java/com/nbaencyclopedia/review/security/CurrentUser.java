package com.nbaencyclopedia.review.security;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.ErrorResponseException;

/**
 * Who is calling, read from the JWT claims identity-service put there.
 * The ADMIN role in the token lets a user reach the voting endpoints; the service then
 * also checks its own admin_member table, which follows RoleGranted / RoleRevoked.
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

    public boolean isSuperAdmin() {
        return roles.contains("SUPER_ADMIN");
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
