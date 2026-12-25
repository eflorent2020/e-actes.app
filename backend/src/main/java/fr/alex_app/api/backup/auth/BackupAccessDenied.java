package fr.alex_app.api.backup.auth;

/**
 * A refused backup request. The reason is for the log only: the answer never says which check failed (401 and 403
 * carry a generic challenge, as ocr and mcp do), except for the codes the plugin must act on (DEVICE_REVOKED,
 * CLIENT_TOO_OLD).
 */
final class BackupAccessDenied extends RuntimeException {

    private final int status;
    private final String code;
    private final boolean wipe;

    private BackupAccessDenied(int status, String code, String reason) {
        this(status, code, reason, false);
    }

    private BackupAccessDenied(int status, String code, String reason, boolean wipe) {
        super(reason);
        this.status = status;
        this.code = code;
        this.wipe = wipe;
    }

    static BackupAccessDenied invalidToken(String reason) {
        return new BackupAccessDenied(401, "INVALID_TOKEN", reason);
    }

    static BackupAccessDenied insufficientScope(String reason) {
        return new BackupAccessDenied(403, "FORBIDDEN", reason);
    }

    /** @param wipe the lawyer asked this device to erase its vault (told to the device, best effort) */
    static BackupAccessDenied deviceRevoked(boolean wipe) {
        return new BackupAccessDenied(403, "DEVICE_REVOKED", "this device was removed from the account", wipe);
    }

    boolean wipe() {
        return wipe;
    }

    static BackupAccessDenied clientTooOld(String reason) {
        return new BackupAccessDenied(426, "CLIENT_TOO_OLD", reason);
    }

    int status() {
        return status;
    }

    String code() {
        return code;
    }
}
