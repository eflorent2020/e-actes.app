package fr.alex_app.api.account;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.account.AccountDtos.AdminUser;
import fr.alex_app.api.account.AccountDtos.Role;
import fr.alex_app.api.account.AccountDtos.RolesRequest;
import fr.alex_app.api.account.AccountDtos.UserPage;
import fr.alex_app.api.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** User administration, role ADMIN (enforced in SecurityConfig for /admin/**). */
@RestController
@RequestMapping("/admin/users")
@Validated
class AdminController {

    private final AdminService admin;

    AdminController(AdminService admin) {
        this.admin = admin;
    }

    @GetMapping
    UserPage list(@RequestParam(required = false) @Size(max = 254) String q,
            @RequestParam(required = false) Role role,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return admin.list(q, role, page, size);
    }

    @PutMapping("/{userId}/roles")
    @fr.alex_app.api.security.otp.SensitiveAdminAction("change the roles of a user")
    AdminUser setRoles(@AuthenticationPrincipal AuthUser actor, @PathVariable UUID userId,
            @Valid @RequestBody RolesRequest body) {
        return admin.setRoles(actor.id(), userId, body.roles());
    }
}
