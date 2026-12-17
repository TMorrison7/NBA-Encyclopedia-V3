package com.nbaencyclopedia.identity.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import com.nbaencyclopedia.identity.config.IdentityProperties;
import com.nbaencyclopedia.identity.config.Ids;
import com.nbaencyclopedia.identity.events.IdentityEvents.AccountStatusChanged;
import com.nbaencyclopedia.identity.events.IdentityEvents.EmailVerificationRequested;
import com.nbaencyclopedia.identity.events.IdentityEvents.EmailVerified;
import com.nbaencyclopedia.identity.events.IdentityEvents.RoleGranted;
import com.nbaencyclopedia.identity.events.IdentityEvents.RoleRevoked;
import com.nbaencyclopedia.identity.events.IdentityEvents.UserRegistered;
import com.nbaencyclopedia.identity.outbox.OutboxWriter;

/**
 * Signup, email verification and role changes. Every public method is one
 * transaction that changes the account AND writes its events to the outbox.
 */
@Service
public class AccountService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserAccountRepository accounts;
    private final EmailVerificationTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final OutboxWriter outbox;
    private final IdentityProperties properties;
    private final Clock clock;

    AccountService(UserAccountRepository accounts, EmailVerificationTokenRepository tokens,
                   PasswordEncoder passwordEncoder, OutboxWriter outbox,
                   IdentityProperties properties, Clock clock) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public UserAccount signUp(String rawUsername, String rawEmail, String rawPassword, LocalDate dateOfBirth) {
        String username = rawUsername.trim();
        String email = normalize(rawEmail);
        // Friendly early checks. The unique indexes are the real guarantee: two signups racing
        // for the same name both pass these checks, and the database rejects the second (see saveAndFlush).
        if (accounts.existsByEmail(email)) {
            throw AccountProblems.emailTaken();
        }
        if (accounts.existsByUsername(username)) {
            throw AccountProblems.usernameTaken();
        }
        Instant now = clock.instant();
        // bcrypt via DelegatingPasswordEncoder: the hash is stored as "{bcrypt}$2a$10$..."
        UserAccount account = UserAccount.register(Ids.newId(), username, email, passwordEncoder.encode(rawPassword), dateOfBirth, now);
        try {
            accounts.saveAndFlush(account); // flush now so a unique-index clash surfaces here, not at commit
        } catch (DataIntegrityViolationException e) {
            String message = String.valueOf(e.getMostSpecificCause().getMessage());
            throw message.contains("uk_user_account_username") ? AccountProblems.usernameTaken() : AccountProblems.emailTaken();
        }

        UUID registeredEventId = outbox.append(account.getId(),
                new UserRegistered(account.getId(), username, email, dateOfBirth));
        String link = issueVerificationToken(account, now);
        outbox.append(account.getId(), new EmailVerificationRequested(account.getId(), email, link),
                registeredEventId, registeredEventId);
        return account;
    }

    @Transactional
    public UserAccount verifyEmail(String rawToken) {
        Instant now = clock.instant();
        EmailVerificationToken token = tokens.findById(sha256(rawToken))
                .filter(t -> t.isUsable(now))
                .orElseThrow(AccountProblems::invalidVerificationToken);
        token.markUsed(now);

        UserAccount account = accounts.findById(token.getUserId()).orElseThrow(AccountProblems::invalidVerificationToken);
        AccountStatus before = account.getStatus();
        if (account.verifyEmail(now)) {
            UUID verifiedEventId = outbox.append(account.getId(), new EmailVerified(account.getId()));
            outbox.append(account.getId(),
                    new AccountStatusChanged(account.getId(), before, account.getStatus(), "email verified"),
                    verifiedEventId, verifiedEventId);

            // Bootstrap: the configured owner email becomes super admin (and admin) on verification.
            if (properties.isSuperAdminEmail(account.getEmail())) {
                for (Role role : new Role[] {Role.ADMIN, Role.SUPER_ADMIN}) {
                    if (account.grant(role, null, now)) {
                        outbox.append(account.getId(), new RoleGranted(account.getId(), role, null),
                                verifiedEventId, verifiedEventId);
                    }
                }
            }
        }
        return account;
    }

    /** Always succeeds silently, so this endpoint can't be used to find out which emails have accounts. */
    @Transactional
    public void resendVerification(String rawEmail) {
        accounts.findByEmail(normalize(rawEmail))
                .filter(account -> account.getStatus() == AccountStatus.PENDING_VERIFICATION)
                .ifPresent(account -> {
                    String link = issueVerificationToken(account, clock.instant());
                    outbox.append(account.getId(),
                            new EmailVerificationRequested(account.getId(), account.getEmail(), link));
                });
    }

    /** Super admin appoints an admin. Only ADMIN goes through here; AUTHOR comes from the author-application saga. */
    @Transactional
    public void grantAdmin(UUID userId, UUID superAdminId) {
        UserAccount account = accounts.findById(userId).orElseThrow(AccountProblems::userNotFound);
        if (account.grant(Role.ADMIN, superAdminId, clock.instant())) {
            outbox.append(userId, new RoleGranted(userId, Role.ADMIN, superAdminId));
        }
    }

    @Transactional
    public void revokeAdmin(UUID userId, UUID superAdminId) {
        UserAccount account = accounts.findById(userId).orElseThrow(AccountProblems::userNotFound);
        if (account.hasRole(Role.SUPER_ADMIN)) {
            throw AccountProblems.roleNotAssignable(Role.ADMIN);
        }
        if (account.revoke(Role.ADMIN, clock.instant())) {
            outbox.append(userId, new RoleRevoked(userId, Role.ADMIN, superAdminId));
        }
    }

    private String issueVerificationToken(UserAccount account, Instant now) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(new EmailVerificationToken(sha256(rawToken), account.getId(),
                now.plus(properties.verificationTokenTtl())));
        return UriComponentsBuilder.fromUriString(properties.verificationUrl())
                .queryParam("token", rawToken)
                .build()
                .toUriString();
    }

    static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    static String sha256(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
