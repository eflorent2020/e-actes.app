package fr.alex_app.api.backup.crypto;

/** A refusal of the backup protocol, with the same stable code as the plugin's ProtocolError. */
final class ProtocolException extends RuntimeException {

    private final String code;

    ProtocolException(String code) {
        super(code);
        this.code = code;
    }

    String code() {
        return code;
    }
}
