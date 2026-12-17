package com.nbaencyclopedia.identity.events;

import java.time.LocalDate;
import java.util.UUID;

import com.nbaencyclopedia.identity.account.AccountStatus;
import com.nbaencyclopedia.identity.account.Role;

/**
 * Payloads of the events this service publishes. They mirror
 * contracts/schemas/identity/*.v1.schema.json. Keep them in step when either changes.
 * Other services do NOT import these classes: each writes its own from the schemas.
 */
public final class IdentityEvents {

    private IdentityEvents() {}

    public static final String TOPIC = "identity.events.v1";
    public static final String AGGREGATE_USER = "User";

    /** Every payload knows its own event name and version. */
    public sealed interface IdentityEvent {
        String eventType();

        default int eventVersion() {
            return 1;
        }
    }

    public record UserRegistered(UUID userId, String username, String email, LocalDate dateOfBirth) implements IdentityEvent {
        public String eventType() { return "UserRegistered"; }
    }

    public record EmailVerificationRequested(UUID userId, String email, String verificationUrl) implements IdentityEvent {
        public String eventType() { return "EmailVerificationRequested"; }
    }

    public record EmailVerified(UUID userId) implements IdentityEvent {
        public String eventType() { return "EmailVerified"; }
    }

    public record RoleGranted(UUID userId, Role role, UUID by) implements IdentityEvent {
        public String eventType() { return "RoleGranted"; }
    }

    public record RoleRevoked(UUID userId, Role role, UUID by) implements IdentityEvent {
        public String eventType() { return "RoleRevoked"; }
    }

    public record AccountStatusChanged(UUID userId, AccountStatus from, AccountStatus to, String reason)
            implements IdentityEvent {
        public String eventType() { return "AccountStatusChanged"; }
    }
}
