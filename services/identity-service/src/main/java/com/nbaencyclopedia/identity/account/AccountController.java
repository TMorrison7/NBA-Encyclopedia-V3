package com.nbaencyclopedia.identity.account;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
class AccountController {

    private final AccountService accountService;

    AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    // ---- request and response bodies, validated with Bean Validation ----

    record SignupRequest(
            // 3-30 letters, digits or underscores, so it is safe in URLs and @mentions
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_]{3,30}$", message = "3-30 letters, digits or underscores") String username,
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(min = 8, max = 128) String password,
            @NotNull @Past LocalDate dateOfBirth) {}

    record VerifyRequest(@NotBlank String token) {}

    record ResendRequest(@NotBlank @Email String email) {}

    record AccountResponse(UUID userId, String username, String email, AccountStatus status) {
        static AccountResponse of(UserAccount account) {
            return new AccountResponse(account.getId(), account.getUsername(), account.getEmail(), account.getStatus());
        }
    }

    // ---- public endpoints ----

    @PostMapping("/users")
    ResponseEntity<AccountResponse> signUp(@Valid @RequestBody SignupRequest request) {
        UserAccount account = accountService.signUp(request.username(), request.email(), request.password(), request.dateOfBirth());
        var location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(account.getId()).toUri();
        return ResponseEntity.created(location).body(AccountResponse.of(account));
    }

    @PostMapping("/users/verify")
    AccountResponse verify(@Valid @RequestBody VerifyRequest request) {
        return AccountResponse.of(accountService.verifyEmail(request.token()));
    }

    @PostMapping("/users/verify/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void resend(@Valid @RequestBody ResendRequest request) {
        accountService.resendVerification(request.email());
    }

    // ---- super admin only: appoint and remove admins ----

    @PutMapping("/admin/users/{id}/roles/ADMIN")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void grantAdmin(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        accountService.grantAdmin(id, UUID.fromString(jwt.getSubject()));
    }

    @DeleteMapping("/admin/users/{id}/roles/ADMIN")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revokeAdmin(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        accountService.revokeAdmin(id, UUID.fromString(jwt.getSubject()));
    }
}
