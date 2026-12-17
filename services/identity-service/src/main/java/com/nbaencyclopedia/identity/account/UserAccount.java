package com.nbaencyclopedia.identity.account;

import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * The account aggregate. State changes go through methods that check the rules,
 * so the rest of the code cannot put an account into an impossible state.
 */
@Entity
@Table(name = "user_account")
public class UserAccount {

    @Id
    private UUID id;

    /** Public handle. Unique ignoring case (enforced by the database collation). */
    @Column(nullable = false, unique = true, length = 30)
    private String username;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status;

    @Column(name = "suspended_until")
    private Instant suspendedUntil;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_role", joinColumns = @JoinColumn(name = "user_id"))
    private Set<RoleGrant> roles = new HashSet<>();

    /** Optimistic locking: two concurrent updates to one account cannot both win. */
    @Version
    private Long version; // null until first saved, which tells Spring Data the entity is new

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserAccount() {
        // for JPA
    }

    public static UserAccount register(UUID id, String username, String email, String passwordHash, LocalDate dateOfBirth, Instant now) {
        UserAccount account = new UserAccount();
        account.id = id;
        account.username = username;
        account.email = email;
        account.passwordHash = passwordHash;
        account.dateOfBirth = dateOfBirth;
        account.status = AccountStatus.PENDING_VERIFICATION;
        account.createdAt = now;
        account.updatedAt = now;
        account.roles.add(new RoleGrant(Role.READER, null, now));
        return account;
    }

    /** Returns false when the email was already verified, so callers can stay idempotent. */
    public boolean verifyEmail(Instant now) {
        if (status != AccountStatus.PENDING_VERIFICATION) {
            return false;
        }
        emailVerifiedAt = now;
        status = AccountStatus.ACTIVE;
        updatedAt = now;
        return true;
    }

    /** Returns false when the user already had the role. */
    public boolean grant(Role role, UUID grantedBy, Instant now) {
        if (hasRole(role)) {
            return false;
        }
        roles.add(new RoleGrant(role, grantedBy, now));
        updatedAt = now;
        return true;
    }

    /** Returns false when the user did not have the role. READER can never be removed. */
    public boolean revoke(Role role, Instant now) {
        if (role == Role.READER) {
            throw new IllegalArgumentException("READER cannot be revoked");
        }
        boolean removed = roles.removeIf(grant -> grant.role() == role);
        if (removed) {
            updatedAt = now;
        }
        return removed;
    }

    public boolean hasRole(Role role) {
        return roles.stream().anyMatch(grant -> grant.role() == role);
    }

    public Set<Role> roleSet() {
        Set<Role> result = EnumSet.noneOf(Role.class);
        roles.forEach(grant -> result.add(grant.role()));
        return result;
    }

    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public boolean isEmailVerified() { return emailVerifiedAt != null; }
    public AccountStatus getStatus() { return status; }
    public Instant getSuspendedUntil() { return suspendedUntil; }
    public Long getVersion() { return version; }
}
