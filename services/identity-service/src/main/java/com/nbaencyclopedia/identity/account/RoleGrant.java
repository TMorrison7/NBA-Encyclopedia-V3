package com.nbaencyclopedia.identity.account;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** One row of user_role. A record works as a JPA embeddable. */
@Embeddable
public record RoleGrant(
        @Enumerated(EnumType.STRING) @Column(name = "role", nullable = false) Role role,
        @Column(name = "granted_by") UUID grantedBy,
        @Column(name = "granted_at", nullable = false) Instant grantedAt) {
}
