package app.eactes.api.account;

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

    public enum Role { USER, ADMIN, CUSTOMER, FREEBIE }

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

    public record Account(UUID id, String email, List<String> roles, String locale, boolean emailVerified,
            Instant createdAt, Instant passwordChangedAt) {

        static Account of(UserRepository.User u) {
            return new Account(u.id(), u.email(), u.roles(), u.locale(), u.verified(), u.createdAt(),
                    u.passwordChangedAt());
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
