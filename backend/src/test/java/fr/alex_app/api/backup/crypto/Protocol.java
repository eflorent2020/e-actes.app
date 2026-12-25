package fr.alex_app.api.backup.crypto;

import static fr.alex_app.api.backup.crypto.Enc.enc;
import static fr.alex_app.api.backup.crypto.Enc.u64;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.KDF;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.bouncycastle.jce.ECNamedCurveTable;

/**
 * The rest of the backup protocol (plugin's BACKUP-CRYPTO.md), in Java with the JCA only (plus Bouncy Castle for the
 * one P-256 base-point multiplication the JCA does not expose). Test scope: it exists so that the shared vectors are
 * checked by a second language; the API itself only needs {@link Enc} and {@link CommitBody} in production.
 */
final class Protocol {

    static final int FORMAT = 1;
    static final int SUITE = 1;
    private static final ECParameterSpec P256 = p256();
    static final BigInteger N = P256.getOrder();

    private Protocol() {
    }

    private static ECParameterSpec p256() {
        try {
            AlgorithmParameters ap = AlgorithmParameters.getInstance("EC");
            ap.init(new ECGenParameterSpec("secp256r1"));
            return ap.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- primitives ----------

    static byte[] hkdf(byte[] ikm, byte[] info) throws GeneralSecurityException {
        KDF kdf = KDF.getInstance("HKDF-SHA256");
        return kdf.deriveData(HKDFParameterSpec.ofExtract().addIKM(ikm).addSalt(new byte[32]).thenExpand(info, 32));
    }

    static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    static byte[] sha256(byte[] data) {
        return CommitBody.sha256(data);
    }

    static byte[] gcm(int mode, byte[] key, byte[] nonce, byte[] input, byte[] aad) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        c.updateAAD(aad);
        try {
            return c.doFinal(input);
        } catch (AEADBadTagException e) {
            throw new ProtocolException("DECRYPT_FAILED");
        }
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }

    static void checkHeader(byte[] b, int minLength) {
        if (b.length < minLength) {
            throw new ProtocolException("TRUNCATED");
        }
        if (b[0] != FORMAT || b[1] != SUITE) {
            throw new ProtocolException("UNKNOWN_VERSION");
        }
    }

    // ---------- P-256 ----------

    /** Uncompressed SEC1 public key (0x04 ‖ x ‖ y) of a scalar. */
    static byte[] publicOf(byte[] scalar) {
        return ECNamedCurveTable.getParameterSpec("secp256r1").getG().multiply(new BigInteger(1, scalar)).normalize().getEncoded(false);
    }

    static PrivateKey privateKey(byte[] scalar) throws GeneralSecurityException {
        return KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, scalar), P256));
    }

    static PublicKey publicKey(byte[] sec1) throws GeneralSecurityException {
        if (sec1.length != 65 || sec1[0] != 4) {
            throw new ProtocolException("BAD_PUBLIC_KEY");
        }
        ECPoint w = new ECPoint(new BigInteger(1, Arrays.copyOfRange(sec1, 1, 33)), new BigInteger(1, Arrays.copyOfRange(sec1, 33, 65)));
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, P256));
    }

    static byte[] ecdh(byte[] scalar, byte[] pub) throws GeneralSecurityException {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(privateKey(scalar));
        ka.doPhase(publicKey(pub), true);
        return ka.generateSecret();
    }

    static boolean validScalar(byte[] d) {
        BigInteger v = new BigInteger(1, d);
        return v.signum() > 0 && v.compareTo(N) < 0;
    }

    // ---------- keys ----------

    static byte[] epochKey(byte[] mk, byte[] vaultId, long epoch, String label) throws GeneralSecurityException {
        return hkdf(mk, enc(label, vaultId, u64(epoch)));
    }

    static byte[] objectKey(byte[] kContent, byte[] vaultId, long epoch, byte[] objectId) throws GeneralSecurityException {
        return hkdf(kContent, enc("obj", vaultId, u64(epoch), objectId));
    }

    static byte[] entryKey(byte[] kMeta, byte[] vaultId, long epoch, byte[] fileId) throws GeneralSecurityException {
        return hkdf(kMeta, enc("entry", vaultId, u64(epoch), fileId));
    }

    /** First valid recovery scalar and its counter. */
    record Recovery(byte[] d, int counter) {
    }

    static Recovery recovery(byte[] entropy, byte[] vaultId) throws GeneralSecurityException {
        for (int c = 0; c < 64; c++) {
            byte[] d = hkdf(entropy, enc("recovery-key", vaultId, u64(c)));
            if (validScalar(d)) {
                return new Recovery(d, c);
            }
        }
        throw new ProtocolException("NO_VALID_SCALAR");
    }

    static int pickScalar(List<byte[]> candidates) {
        for (int i = 0; i < candidates.size(); i++) {
            if (validScalar(candidates.get(i))) {
                return i;
            }
        }
        throw new ProtocolException("NO_VALID_SCALAR");
    }

    // ---------- ECIES ----------

    static byte[] wrap(byte[] recipientPub, byte[] message, byte[] ctx, byte[] ephScalar, byte[] nonce) throws GeneralSecurityException {
        byte[] ephPub = publicOf(ephScalar);
        byte[] k = hkdf(ecdh(ephScalar, recipientPub), enc("ecies", ctx, ephPub, recipientPub));
        return concat(new byte[] {FORMAT, SUITE}, ephPub, nonce, gcm(Cipher.ENCRYPT_MODE, k, nonce, message, enc("ecies", ctx)));
    }

    static byte[] unwrap(byte[] ownScalar, byte[] env, byte[] ctx) throws GeneralSecurityException {
        checkHeader(env, 2 + 65 + 12 + 16);
        byte[] ephPub = Arrays.copyOfRange(env, 2, 67);
        byte[] k = hkdf(ecdh(ownScalar, ephPub), enc("ecies", ctx, ephPub, publicOf(ownScalar)));
        return gcm(Cipher.DECRYPT_MODE, k, Arrays.copyOfRange(env, 67, 79), Arrays.copyOfRange(env, 79, env.length), enc("ecies", ctx));
    }

    // ---------- keyring ----------

    record Device(byte[] deviceId, byte[] pub) {
    }

    static byte[] keyringHeader(byte[] vaultId, long epoch, byte[] recPub, List<Device> devices) {
        List<Device> sorted = devices.stream().sorted((a, b) -> Arrays.compareUnsigned(a.deviceId(), b.deviceId())).toList();
        List<byte[]> fields = new java.util.ArrayList<>(List.of(vaultId, u64(epoch), sha256(recPub), u64(sorted.size())));
        for (Device d : sorted) {
            fields.add(d.deviceId());
            fields.add(sha256(d.pub()));
        }
        return enc("keyring", fields.toArray(byte[][]::new));
    }

    static byte[] sealPrevious(byte[] kRing, byte[] vaultId, long epoch, byte[] previousMk, byte[] nonce) throws GeneralSecurityException {
        return concat(new byte[] {FORMAT, SUITE}, nonce, gcm(Cipher.ENCRYPT_MODE, kRing, nonce, previousMk, enc("prev", vaultId, u64(epoch))));
    }

    // ---------- objects ----------

    static byte[] encryptObject(byte[] kContent, byte[] vaultId, long epoch, byte[] objectId, byte[] content, byte[] nonce) throws GeneralSecurityException {
        byte[] k = objectKey(kContent, vaultId, epoch, objectId);
        byte[] sealed = gcm(Cipher.ENCRYPT_MODE, k, nonce, content, enc("object", vaultId, u64(epoch), objectId));
        return concat(new byte[] {FORMAT, SUITE}, u64(epoch), objectId, nonce, sealed);
    }

    static byte[] decryptObject(byte[] kContent, byte[] vaultId, byte[] expectedObjectId, long expectedEpoch, byte[] blob) throws GeneralSecurityException {
        checkHeader(blob, 2 + 8 + 16 + 12 + 16);
        long epoch = java.nio.ByteBuffer.wrap(blob, 2, 8).getLong();
        byte[] objectId = Arrays.copyOfRange(blob, 10, 26);
        if (!Arrays.equals(objectId, expectedObjectId) || epoch != expectedEpoch) {
            throw new ProtocolException("OBJECT_MISMATCH");
        }
        byte[] k = objectKey(kContent, vaultId, epoch, objectId);
        return gcm(Cipher.DECRYPT_MODE, k, Arrays.copyOfRange(blob, 26, 38), Arrays.copyOfRange(blob, 38, blob.length), enc("object", vaultId, u64(epoch), objectId));
    }

    // ---------- content: codec ‖ data (BACKUP-CRYPTO.md §5.3) ----------

    /**
     * The original file from a decrypted object's clear: codec read, Brotli decompression bounded by {@code size},
     * then exact size and contentMac checked.
     */
    static byte[] unpack(byte[] clear, long size, byte[] kCmp, byte[] contentMac) throws GeneralSecurityException {
        if (clear.length == 0 || size < 0 || size > Integer.MAX_VALUE - 1) {
            throw new ProtocolException("BAD_CONTENT");
        }
        byte[] body = Arrays.copyOfRange(clear, 1, clear.length);
        byte[] data = switch (clear[0]) {
            case 0 -> body;
            case 1 -> unbrotli(body, (int) size);
            default -> throw new ProtocolException("UNKNOWN_CODEC");
        };
        if (data.length != size) {
            throw new ProtocolException("CONTENT_SIZE");
        }
        if (!MessageDigest.isEqual(hmac(kCmp, data), contentMac)) {
            throw new ProtocolException("CONTENT_MAC");
        }
        return data;
    }

    /** Reads at most size + 1 bytes: one more than size is a refusal (no decompression bomb). */
    private static byte[] unbrotli(byte[] stream, int size) {
        try (var in = new org.brotli.dec.BrotliInputStream(new java.io.ByteArrayInputStream(stream))) {
            byte[] out = in.readNBytes(size + 1);
            if (out.length > size) {
                throw new ProtocolException("CONTENT_TOO_LARGE");
            }
            return out;
        } catch (java.io.IOException e) {
            throw new ProtocolException("BAD_COMPRESSION");
        }
    }

    // ---------- metadata ----------

    static byte[] metaAad(byte[] vaultId, long epoch, byte[] fileId, BigInteger revision, BigInteger commit) {
        return enc("meta", vaultId, u64(epoch), fileId, u64(revision), u64(commit));
    }

    static byte[] encryptMeta(byte[] kMeta, byte[] vaultId, long epoch, byte[] fileId, BigInteger revision, BigInteger commit, byte[] cbor, byte[] nonce)
            throws GeneralSecurityException {
        byte[] k = entryKey(kMeta, vaultId, epoch, fileId);
        return concat(new byte[] {FORMAT, SUITE}, nonce, gcm(Cipher.ENCRYPT_MODE, k, nonce, cbor, metaAad(vaultId, epoch, fileId, revision, commit)));
    }

    /** Decrypts metadata with the visible fields as AAD, decodes it strictly and checks its fields 0 to 13. */
    static Map<Integer, Object> decryptMeta(byte[] kMeta, byte[] vaultId, long epoch, byte[] fileId, BigInteger revision, BigInteger commit, byte[] meta)
            throws GeneralSecurityException {
        checkHeader(meta, 2 + 12 + 16);
        byte[] k = entryKey(kMeta, vaultId, epoch, fileId);
        byte[] plain = gcm(Cipher.DECRYPT_MODE, k, Arrays.copyOfRange(meta, 2, 14), Arrays.copyOfRange(meta, 14, meta.length), metaAad(vaultId, epoch, fileId, revision, commit));
        if (!(Cbor.decode(plain) instanceof Map<?, ?> m) || m.size() != 14) {
            throw new ProtocolException("META_FIELDS");
        }
        @SuppressWarnings("unchecked")
        Map<Integer, Object> fields = (Map<Integer, Object>) m;
        return fields;
    }

    // ---------- pairing ----------

    static final String PAIRING_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    static String normalizePairingCode(String typed) {
        String c = typed.toUpperCase(java.util.Locale.ROOT).replaceAll("[\\s-]", "").replace('O', '0').replace('I', '1').replace('L', '1');
        if (c.length() != 10 || !c.chars().allMatch(ch -> PAIRING_ALPHABET.indexOf(ch) >= 0)) {
            throw new ProtocolException("BAD_PAIRING_CODE");
        }
        return c;
    }

    static byte[] pairingKey(String code, byte[] vaultId, byte[] requestId) throws GeneralSecurityException {
        return hkdf(normalizePairingCode(code).getBytes(java.nio.charset.StandardCharsets.US_ASCII), enc("pair", vaultId, requestId));
    }

    static byte[] pairingTag(String code, byte[] vaultId, byte[] requestId, byte[] deviceId, byte[] devPub) throws GeneralSecurityException {
        return hmac(pairingKey(code, vaultId, requestId), enc("pair-key", vaultId, requestId, deviceId, devPub));
    }

    static boolean equal(byte[] a, byte[] b) {
        return MessageDigest.isEqual(a, b);
    }
}
