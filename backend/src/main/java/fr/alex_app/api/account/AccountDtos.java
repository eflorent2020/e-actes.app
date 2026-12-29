package fr.alex_app.api.account;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request and response bodies of the account endpoints (schemas of openapi.yaml). */
public final class AccountDtos {

    private AccountDtos() {
    }

    public enum Role { USER, ADMIN, CUSTOMER, FREEBIE, BACKUP_BETA, LLM_ROUTER, BILLING_TESTER }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull @Size(max = 128) String password,
            @Pattern(regexp = "fr|en") String locale,
            @AssertTrue Boolean acceptTerms) {
    }

    public record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {
    }

    public record LoginRequest(@NotBlank @Email @Size(max = 254) String email, @NotNull @Size(max = 128) String password) {
    }

    public record TokenRequest(@NotNull @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String token) {
    }

    public record ResetPasswordRequest(
            @NotNull @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String token,
            @NotNull @Size(max = 128) String newPassword) {
    }

    public record ChangePasswordRequest(@NotNull @Size(max = 128) String currentPassword,
            @NotNull @Size(max = 128) String newPassword) {
    }

    public record PasswordRequest(@NotNull @Size(max = 128) String password) {
    }

    public record RolesRequest(@NotEmpty Set<Role> roles) {
    }

    public record Message(String message) {
    }

    /**
     * What the site posts as the billing profile. The three numbers arrive as typed ("123 456 782"): shapes and
     * keys are BillingRules' job, this only bounds what is read. An optional field may arrive empty.
     */
    public record BillingRequest(@NotBlank @Size(max = 160) String company,
            @jakarta.validation.constraints.NotNull @jakarta.validation.Valid AddressRequest address,
            @NotBlank @Size(max = 24) String siren, @Size(max = 24) String siret, @Size(max = 24) String vatNumber) {
    }

    /** The address as typed (BillingRules normalizes and checks it); `country` empty means France. */
    public record AddressRequest(@NotBlank @Size(max = 200) String line1, @Size(max = 200) String line2,
            @NotBlank @Size(max = 12) String postalCode, @NotBlank @Size(max = 100) String city,
            @Size(max = 2) String country) {
    }

    /** alex.billing_profile as the account sees it: normalized digits, no separator, never re-formatted. */
    public record Billing(String company, PostalAddress address, String siren, String siret, String vatNumber,
            Instant updatedAt) {
    }

    /** `mfaRequired` only on the login answer: an administrator must now enter the code of their app. */
    public record Account(UUID id, String email, List<String> roles, String locale, boolean emailVerified,
            Instant createdAt, Instant passwordChangedAt, Billing billing,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            Boolean mfaRequired) {

        static Account of(UserRepository.User u, Billing billing) {
            return new Account(u.id(), u.email(), u.roles(), u.locale(), u.verified(), u.createdAt(),
                    u.passwordChangedAt(), billing, null);
        }
    }

    public record AdminUser(UUID id, String email, List<String> roles, String locale, boolean emailVerified,
            Instant createdAt, Instant passwordChangedAt, Instant lastLoginAt, Instant lockedUntil) {

        static AdminUser of(UserRepository.User u) {
            return new AdminUser(u.id(), u.email(), u.roles(), u.locale(), u.verified(), u.createdAt(),
                    u.passwordChangedAt(), u.lastLoginAt(), u.lockedUntil());
        }
    }

    public record UserPage(List<AdminUser> items, int page, int size, long total) {
    }
}
