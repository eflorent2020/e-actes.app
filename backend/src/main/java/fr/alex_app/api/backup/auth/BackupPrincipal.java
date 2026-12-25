package fr.alex_app.api.backup.auth;

import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Who calls a backup route, once {@link BackupAuthFilter} has checked the access token, its DPoP proof, the device
 * (grant) and the plugin version: the account ({@code sub}) and the device ({@code sid}, the OAuth grant).
 */
public record BackupPrincipal(UUID userId, UUID grantId, ClientVersion client) {

    static final String ATTRIBUTE = BackupPrincipal.class.getName();

    public static BackupPrincipal of(HttpServletRequest request) {
        if (!(request.getAttribute(ATTRIBUTE) instanceof BackupPrincipal p)) {
            throw new IllegalStateException("backup route without BackupAuthFilter");
        }
        return p;
    }
}
