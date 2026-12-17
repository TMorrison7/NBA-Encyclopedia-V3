package com.nbaencyclopedia.identity.security;

import java.util.Locale;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.nbaencyclopedia.identity.account.UserAccount;
import com.nbaencyclopedia.identity.account.UserAccountRepository;

/**
 * Used by the login form, which accepts either the username or the email.
 * Whatever was typed, the signed-in principal name is always the email, so the rest of
 * the authorization server (and TokenClaimsCustomizer) sees one stable name per account.
 * Accounts that have not verified their email, or are deleted, are "disabled" and cannot sign in.
 */
@Service
class AccountUserDetailsService implements UserDetailsService {

    private final UserAccountRepository accounts;

    AccountUserDetailsService(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String login) {
        String value = login.trim();
        // Usernames cannot contain "@", so an "@" means the user typed their email.
        UserAccount account = (value.contains("@")
                        ? accounts.findByEmail(value.toLowerCase(Locale.ROOT))
                        : accounts.findByUsername(value))
                .orElseThrow(() -> new UsernameNotFoundException("Bad credentials"));
        return User.withUsername(account.getEmail())
                .password(account.getPasswordHash())
                .disabled(!account.getStatus().canSignIn())
                .authorities(account.roleSet().stream()
                        .map(role -> new SimpleGrantedAuthority("ROLE_" + role.name()))
                        .toList())
                .build();
    }
}
