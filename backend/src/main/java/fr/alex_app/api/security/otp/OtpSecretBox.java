package fr.alex_app.api.security.otp;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.config.AdminMfaProperties;

/**
 * TOTP secrets at rest: AES-256-GCM under the master key, the account id as associated data (a ciphertext copied to
 * another account does not decrypt). Stored as IV (12 bytes) followed by ciphertext and tag.
 */
@Component
public class OtpSecretBox {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final String keyId;
    private final SecureRandom random = new SecureRandom();

    public OtpSecretBox(AdminMfaProperties properties) {
        String raw = properties.masterKey();
        this.keyId = properties.keyId();
        if (raw == null || raw.isBlank()) {
            this.key = null;
            return;
        }
        byte[] bytes = Base64.getDecoder().decode(raw.strip());
        if (bytes.length != 32) {
            throw new IllegalStateException("alex.admin-mfa.master-key must be 32 bytes (base64)");
        }
        this.key = new SecretKeySpec(bytes, "AES");
    }

    public boolean configured() {
        return key != null;
    }

    public String keyId() {
        return keyId;
    }

    public byte[] seal(byte[] secret, UUID userId) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] sealed = cipher(Cipher.ENCRYPT_MODE, iv, userId).doFinalUnchecked(secret);
        return ByteBuffer.allocate(IV_BYTES + sealed.length).put(iv).put(sealed).array();
    }

    public byte[] open(byte[] stored, UUID userId) {
        byte[] iv = java.util.Arrays.copyOfRange(stored, 0, IV_BYTES);
        byte[] sealed = java.util.Arrays.copyOfRange(stored, IV_BYTES, stored.length);
        return cipher(Cipher.DECRYPT_MODE, iv, userId).doFinalUnchecked(sealed);
    }

    private Op cipher(int mode, byte[] iv, UUID userId) {
        if (key == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OTP_NOT_CONFIGURED",
                    "The second factor is not configured on this server (ALEX_OTP_MASTER_KEY).");
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(userId.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            return new Op(c);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Op(Cipher cipher) {
        byte[] doFinalUnchecked(byte[] input) {
            try {
                return cipher.doFinal(input);
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("TOTP secret does not decrypt", e);
            }
        }
    }
}
