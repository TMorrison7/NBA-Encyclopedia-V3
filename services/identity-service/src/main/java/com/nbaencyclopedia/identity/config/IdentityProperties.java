package com.nbaencyclopedia.identity.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Everything under "identity:" in application.yaml, bound to a typed record. */
@ConfigurationProperties("identity")
public record IdentityProperties(
        String issuer,
        String verificationUrl,
        Duration verificationTokenTtl,
        String superAdminEmail,
        WebClient webClient,
        Outbox outbox) {

    public record WebClient(String clientId, String redirectUri) {}

    public record Outbox(Duration relayInterval, int batchSize, Duration keepPublishedFor) {}

    public boolean isSuperAdminEmail(String email) {
        return superAdminEmail != null && !superAdminEmail.isBlank() && superAdminEmail.equalsIgnoreCase(email);
    }
}
