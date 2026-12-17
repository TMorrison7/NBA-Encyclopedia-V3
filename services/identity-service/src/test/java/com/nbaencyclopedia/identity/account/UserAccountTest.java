package com.nbaencyclopedia.identity.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** Plain unit tests of the aggregate's rules: no Spring, no database, runs in milliseconds. */
class UserAccountTest {

    private final Instant now = Instant.parse("2026-12-17T12:00:00Z");

    private UserAccount newAccount() {
        return UserAccount.register(UUID.randomUUID(), "KobeFan_24", "fan@example.com", "{bcrypt}hash", LocalDate.of(1999, 4, 12), now);
    }

    @Test
    void newAccountsArePendingReaders() {
        UserAccount account = newAccount();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.PENDING_VERIFICATION);
        assertThat(account.roleSet()).containsExactly(Role.READER);
        assertThat(account.isEmailVerified()).isFalse();
    }

    @Test
    void verifyingTwiceOnlyChangesStateOnce() {
        UserAccount account = newAccount();
        assertThat(account.verifyEmail(now)).isTrue();
        assertThat(account.verifyEmail(now.plusSeconds(60))).isFalse();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.getEmailVerifiedAt()).isEqualTo(now);
    }

    @Test
    void grantAndRevokeAreIdempotent() {
        UserAccount account = newAccount();
        assertThat(account.grant(Role.ADMIN, null, now)).isTrue();
        assertThat(account.grant(Role.ADMIN, null, now)).isFalse();
        assertThat(account.revoke(Role.ADMIN, now)).isTrue();
        assertThat(account.revoke(Role.ADMIN, now)).isFalse();
    }

    @Test
    void readerRoleCannotBeRevoked() {
        assertThatThrownBy(() -> newAccount().revoke(Role.READER, now)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyUnverifiedAndDeletedAccountsAreBlockedFromSigningIn() {
        assertThat(AccountStatus.PENDING_VERIFICATION.canSignIn()).isFalse();
        assertThat(AccountStatus.DELETED.canSignIn()).isFalse();
        assertThat(AccountStatus.ACTIVE.canSignIn()).isTrue();
        assertThat(AccountStatus.SUSPENDED.canSignIn()).isTrue();
        assertThat(AccountStatus.PENDING_DELETION.canSignIn()).isTrue();
    }
}
