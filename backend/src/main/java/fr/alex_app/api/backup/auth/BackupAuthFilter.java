package fr.alex_app.api.backup.auth;

import java.io.IOException;
import java.time.Clock;
import java.util.Collections;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.filter.OncePerRequestFilter;

import fr.alex_app.api.backup.BackupProperties;
import fr.alex_app.api.common.Sql;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Guards every route under /backup/v1 (registered by {@link BackupAuthConfig}), in this order:
 * <ol>
 * <li>the access token and its DPoP proof ({@link BackupTokenVerifier}): 401, or 403 for scope and roles;</li>
 * <li>the device: its OAuth grant must still be live (not revoked, not expired), read in the database on every
 * request, so a revocation applies at once, without waiting for the 5-minute token to expire: 403
 * DEVICE_REVOKED;</li>
 * <li>the plugin version ({@code X-Eactes-Client}, BACKUP-SPEC.md §5.1): missing, malformed or below the minimum
 * is refused on every route, reads included: 426 CLIENT_TOO_OLD with the minimum version.</li>
 * </ol>
 * The token and the proof are never logged.
 */
final class BackupAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(BackupAuthFilter.class);

    private final BackupTokenVerifier verifier;
    private final String issuer;
    private final JdbcClient jdbc;
    private final BackupProperties properties;
    private final Clock clock;

    BackupAuthFilter(BackupTokenVerifier verifier, String issuer, JdbcClient jdbc, BackupProperties properties, Clock clock) {
        this.verifier = verifier;
        this.issuer = issuer;
        this.jdbc = jdbc;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            BackupTokenVerifier.Verified who = verifier.verify(request.getHeader("Authorization"),
                    Collections.list(request.getHeaders("DPoP")), request.getMethod(), urls(request, issuer));
            boolean wipeReport = false;
            if (!liveDevice(who)) {
                boolean wipe = wipeRequested(who);
                // the one call a revoked device may make: report the wipe it was asked for
                wipeReport = wipe && "POST".equals(request.getMethod()) && request.getRequestURI().endsWith("/backup/v1/devices/self:wiped");
                if (!wipeReport) {
                    throw BackupAccessDenied.deviceRevoked(wipe);
                }
            }
            ClientVersion client = ClientVersion.parse(request.getHeader(ClientVersion.HEADER));
            if (client == null || !client.atLeast(properties.minClientVersion())) {
                throw BackupAccessDenied.clientTooOld("plugin below " + properties.minClientVersion());
            }
            request.setAttribute(BackupPrincipal.ATTRIBUTE, new BackupPrincipal(who.userId(), who.grantId(), client));
            chain.doFilter(request, response);
        } catch (BackupAccessDenied e) {
            log.debug("backup request refused ({} {}): {}", e.status(), e.code(), e.getMessage());
            deny(response, e);
        }
    }

    private boolean liveDevice(BackupTokenVerifier.Verified who) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM oauth_grant WHERE id = :grant AND user_id = :user
                    AND client_id = 'eactes-desktop' AND revoked_at IS NULL AND expires_at > :now)""")
                .param("grant", who.grantId()).param("user", who.userId()).param("now", Sql.ts(clock.instant()))
                .query(Boolean.class).single();
    }

    private boolean wipeRequested(BackupTokenVerifier.Verified who) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM oauth_grant WHERE id = :grant AND user_id = :user AND wipe_requested)")
                .param("grant", who.grantId()).param("user", who.userId()).query(Boolean.class).single();
    }

    private void deny(HttpServletResponse response, BackupAccessDenied e) throws IOException {
        response.setStatus(e.status());
        response.setHeader("Cache-Control", "no-store");
        if (e.status() == 401) {
            response.setHeader("WWW-Authenticate", "DPoP error=\"invalid_token\", algs=\"ES256\"");
        } else if ("FORBIDDEN".equals(e.code())) {
            response.setHeader("WWW-Authenticate", "DPoP error=\"insufficient_scope\", scope=\""
                    + verifier.scope() + "\", algs=\"ES256\"");
        }
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        String extra = e.status() == 426 ? ",\"minClientVersion\":\"" + properties.minClientVersion() + "\"" : e.wipe() ? ",\"wipe\":true" : "";
        response.getWriter().write("{\"type\":\"about:blank\",\"status\":" + e.status() + ",\"code\":\"" + e.code()
                + "\",\"detail\":\"" + detail(e) + "\"" + extra + "}");
    }

    private static String detail(BackupAccessDenied e) {
        return switch (e.code()) {
            case "DEVICE_REVOKED" -> "This device was removed from the account: pair it again.";
            case "CLIENT_TOO_OLD" -> "Update the e-actes plugin to resume the backup.";
            case "FORBIDDEN" -> "Your account does not give access to the backup.";
            default -> "Invalid or missing access token or DPoP proof.";
        };
    }

    /**
     * The URLs a proof may name (htu) for this request: as this server received it, and as published — the issuer
     * (the API's public address) followed by the route's path, since the proxy serves https://api.e-actes.app/x as
     * /api/x (the token endpoint is checked the same way: issuer + /oauth/token). Both are the same URL when the issuer
     * already carries the context path (local stacks, the plugin's end-to-end test): a set that tolerates the duplicate.
     */
    static java.util.Set<String> urls(HttpServletRequest request, String issuer) {
        String route = request.getRequestURI().substring(request.getContextPath().length());
        return new java.util.LinkedHashSet<>(java.util.List.of(externalUrl(request), issuer.replaceAll("/+$", "") + route));
    }

    /** The URL the client called (scheme and host as seen behind the proxy), without query: the proof's htu. */
    static String externalUrl(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        int query = url.indexOf("?");
        return query < 0 ? url.toString() : url.substring(0, query);
    }
}
