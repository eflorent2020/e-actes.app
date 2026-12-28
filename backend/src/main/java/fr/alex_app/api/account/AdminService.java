package fr.alex_app.api.account;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import fr.alex_app.api.account.AccountDtos.AdminUser;
import fr.alex_app.api.account.AccountDtos.Role;
import fr.alex_app.api.account.AccountDtos.UserPage;
import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.oauth.GrantRepository;

@Service
public class AdminService {

    private final UserRepository users;
    private final GrantRepository grants;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;
    private final Clock clock;

    public AdminService(UserRepository users, GrantRepository grants,
            org.springframework.jdbc.core.simple.JdbcClient jdbc, Clock clock) {
        this.users = users;
        this.grants = grants;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UserPage list(String q, Role role, int page, int size) {
        String roleName = role == null ? null : role.name();
        List<AdminUser> items = users.list(q, roleName, page, size).stream().map(AdminUser::of).toList();
        return new UserPage(items, page, size, users.count(q, roleName));
    }

    /**
     * USER is always kept. An admin cannot drop their own ADMIN role (so one admin always remains). Removing any
     * role disconnects the user's desktop apps: their access tokens carry the roles.
     */
    @Transactional
    public AdminUser setRoles(UUID actorId, UUID userId, Set<Role> requested) {
        UserRepository.User user = users.lockById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No such user."));
        TreeSet<String> roles = new TreeSet<>();
        roles.add(Role.USER.name());
        requested.forEach(r -> roles.add(r.name()));
        if (actorId.equals(userId) && !roles.contains(Role.ADMIN.name())) {
            throw new ApiException(HttpStatus.CONFLICT, "CANNOT_DEMOTE_SELF", "You cannot remove your own ADMIN role.");
        }
        // Managed roles (CUSTOMER, LLM_ROUTER) follow the account's rights (CONCEPTION-facturation.md §F4).
        List<String> managed = jdbc.sql("SELECT role FROM managed_role").query(String.class).list();
        for (String role : managed) {
            if (roles.contains(role) != user.roles().contains(role)) {
                throw ApiException.validation("roles", "MANAGED_ROLE",
                        role + " follows the account's rights: grant or end a product instead.");
            }
        }
        Instant now = clock.instant();
        users.setRoles(userId, List.copyOf(roles), now);
        if (!roles.containsAll(user.roles())) {
            grants.revokeAllForUser(userId, "ROLES_CHANGED", now);
        }
        return users.findById(userId).map(AdminUser::of).orElseThrow();
    }
}
