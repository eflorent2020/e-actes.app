package fr.alex_app.api.backup;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;

import fr.alex_app.api.backup.crypto.Enc;

/** Shared values and builders of the backup tests (keys, keyring headers, request bodies). */
final class BackupFixtures {

    static final String BACKUP = "https://api.e-actes.app/backup";
    static final String CLIENT = "obsidian-plugin/0.2.0; formats=1-1";
    private static final SecureRandom RANDOM = new SecureRandom();

    private BackupFixtures() {
    }

    /** The proof's ath: base64url SHA-256 of the access token. */
    static String ath(String token) throws Exception {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.getBytes()));
    }

    static byte[] randomPublicKey() {
        try {
            ECKey k = new ECKeyGenerator(Curve.P_256).generate();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(4);
            out.writeBytes(k.getX().decode());
            out.writeBytes(k.getY().decode());
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static byte[] sha256(byte[] b) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(b);
    }

    /** enc("keyring", vaultId, uint64(e), SHA-256(RecPub), uint64(n), (deviceId, SHA-256(DevPub)) sorted). */
    static byte[] keyringHeader(UUID vaultId, long epoch, byte[] recPub, List<BackupDevice> devices) throws Exception {
        List<BackupDevice> sorted = new ArrayList<>(devices);
        sorted.sort(Comparator.comparing(d -> BackupDtos.uuidBytes(d.grantId), java.util.Arrays::compareUnsigned));
        List<byte[]> f = new ArrayList<>(List.of(BackupDtos.uuidBytes(vaultId), Enc.u64(epoch), sha256(recPub), Enc.u64(sorted.size())));
        for (BackupDevice d : sorted) {
            f.add(BackupDtos.uuidBytes(d.grantId));
            f.add(sha256(d.devicePub));
        }
        return Enc.enc("keyring", f.toArray(byte[][]::new));
    }
}
