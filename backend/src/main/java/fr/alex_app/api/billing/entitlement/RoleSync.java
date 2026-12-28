package fr.alex_app.api.billing.entitlement;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import fr.alex_app.api.account.UserRepository;
import fr.alex_app.api.oauth.GrantRepository;

/**
 * The only code that adds or removes a managed role (CONCEPTION-facturation.md §F4): a managed role is in
 * app_user.roles if and only if a live right carries it. Its removal applies the role's own policy: KEEP_DEVICES
 * (LLM_ROUTER) or REVOKE_DEVICES (CUSTOMER, as before). Publishes RoleChanged for the modules that care.
 */
@Component
public class RoleSync {

    /** A managed role was added (`added`) or removed for an account, inside the caller's transaction. */
    public record RoleChanged(UUID userId, String role, boolean added) {
    }

    private final EntitlementRepository entitlements;
    private final UserRepository users;
    private final GrantRepository grants;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public RoleSync(EntitlementRepository entitlements, UserRepository users, GrantRepository grants,
            ApplicationEventPublisher events, Clock clock) {
        this.entitlements = entitlements;
        this.users = users;
        this.grants = grants;
        this.events = events;
        this.clock = clock;
    }

    public void sync(UUID userId) {
        Instant now = clock.instant();
        UserRepository.User user = users.lockById(userId).orElse(null);
        if (user == null) {
            return;
        }
        Map<String, String> managed = entitlements.managedRoles();
        Set<String> live = new TreeSet<>(entitlements.liveRoles(userId, now));
        TreeSet<String> roles = new TreeSet<>(user.roles());
        boolean revokeDevices = false;
        for (Map.Entry<String, String> m : managed.entrySet()) {
            String role = m.getKey();
            boolean has = roles.contains(role);
            boolean should = live.contains(role);
            if (should && !has) {
                roles.add(role);
                events.publishEvent(new RoleChanged(userId, role, true));
            } else if (!should && has) {
                roles.remove(role);
                revokeDevices |= "REVOKE_DEVICES".equals(m.getValue());
                events.publishEvent(new RoleChanged(userId, role, false));
            }
        }
        if (!roles.equals(new TreeSet<>(user.roles()))) {
            users.setRoles(userId, List.copyOf(roles), now);
        }
        if (revokeDevices) {
            grants.revokeAllForUser(userId, "ROLES_CHANGED", now);
        }
    }

    public Set<String> managedRoles() {
        return entitlements.managedRoles().keySet();
    }
}
