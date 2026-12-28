package fr.alex_app.api.llm.config;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.llm.LlmProperties;

/**
 * The providers' API keys at rest (§5.3): AES-256-GCM under ALEX_LLM_MASTER_KEY, the key row's id as associated
 * data (a ciphertext copied to another key or provider does not decrypt). Stored as IV (12 bytes), ciphertext, tag.
 */
@Component
public class LlmSecretBox {

    private static final int IV_BYTES = 12;

    private final SecretKeySpec key;
    private final String keyId;
    private final SecureRandom random = new SecureRandom();

    public LlmSecretBox(LlmProperties properties) {
        this.keyId = properties.keyId();
        String raw = properties.masterKey();
        if (raw == null || raw.isBlank()) {
            this.key = null;
            return;
        }
        byte[] bytes = Base64.getDecoder().decode(raw.strip());
        if (bytes.length != 32) {
            throw new IllegalStateException("alex.llm.master-key must be 32 bytes (base64)");
        }
        this.key = new SecretKeySpec(bytes, "AES");
    }

    public boolean configured() {
        return key != null;
    }

    public String keyId() {
        return keyId;
    }

    public byte[] seal(String secret, UUID keyRowId) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] sealed = run(Cipher.ENCRYPT_MODE, iv, keyRowId, secret.getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.allocate(IV_BYTES + sealed.length).put(iv).put(sealed).array();
    }

    public String open(byte[] stored, UUID keyRowId) {
        byte[] iv = Arrays.copyOfRange(stored, 0, IV_BYTES);
        byte[] plain = run(Cipher.DECRYPT_MODE, iv, keyRowId, Arrays.copyOfRange(stored, IV_BYTES, stored.length));
        return new String(plain, StandardCharsets.UTF_8);
    }

    private byte[] run(int mode, byte[] iv, UUID aad, byte[] input) {
        if (key == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "LLM_NOT_CONFIGURED",
                    "The model router has no master key (ALEX_LLM_MASTER_KEY).");
        }
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, key, new GCMParameterSpec(128, iv));
            c.updateAAD(aad.toString().getBytes(StandardCharsets.US_ASCII));
            return c.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("provider key does not decrypt", e);
        }
    }
}
