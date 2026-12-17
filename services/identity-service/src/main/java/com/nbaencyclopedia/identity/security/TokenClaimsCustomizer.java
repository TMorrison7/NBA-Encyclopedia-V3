package com.nbaencyclopedia.identity.security;

import java.util.List;

import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.identity.account.UserAccountRepository;

/**
 * Shapes the access token every other service reads:
 *   sub = userId (not the email, so emails never travel in tokens); preferred_username for display
 *   roles, account_status, email_verified = what services need to authorize a request
 * Roles are read from the database at the moment the token is issued, so a new role
 * shows up after the next token refresh.
 */
@Component
class TokenClaimsCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

    static final String AUDIENCE = "nba-encyclopedia-api";

    private final UserAccountRepository accounts;

    TokenClaimsCustomizer(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    @Transactional(readOnly = true)
    public void customize(JwtEncodingContext context) {
        if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
            return;
        }
        // Client-credentials tokens (service to service) have no user behind them.
        accounts.findByEmail(context.getPrincipal().getName()).ifPresent(account -> context.getClaims()
                .subject(account.getId().toString())
                .claim("preferred_username", account.getUsername()) // standard OIDC claim name, for display
                .audience(List.of(AUDIENCE))
                .claim("roles", account.roleSet().stream().map(Enum::name).sorted().toList())
                .claim("account_status", account.getStatus().name())
                .claim("email_verified", account.isEmailVerified()));
    }
}
