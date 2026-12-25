package fr.alex_app.api.security;

import java.util.List;
import java.util.UUID;

/** The logged-in user of a request (from the session cookie). */
public record AuthUser(UUID id, String email, List<String> roles, long sessionId) {
}
