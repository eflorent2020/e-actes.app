package app.eactes.api.backup.auth;

/**
 * A refused backup request. The reason is for the log only: the answer never says which check failed (401 and 403
 * carry a generic challenge, as ocr and mcp do), except for the codes the plugin must act on (DEVICE_REVOKED,
 * CLIENT_TOO_OLD).
 */
final class BackupAccessDenied extends RuntimeException {

    private final int status;
    private final String code;

    private BackupAccessDenied(int status, String code, String reason) {
        super(reason);
        this.status = status;
        this.code = code;
    }

    static BackupAccessDenied invalidToken(String reason) {
        return new BackupAccessDenied(401, "INVALID_TOKEN", reason);
    }

    static BackupAccessDenied insufficientScope(String reason) {
        return new BackupAccessDenied(403, "FORBIDDEN", reason);
    }

    static BackupAccessDenied deviceRevoked() {
        return new BackupAccessDenied(403, "DEVICE_REVOKED", "this device was removed from the account");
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
