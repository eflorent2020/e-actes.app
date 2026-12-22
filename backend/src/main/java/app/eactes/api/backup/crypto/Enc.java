package app.eactes.api.backup.crypto;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

/**
 * Canonical length-prefixed encoding of the backup protocol (plugin's BACKUP-CRYPTO.md §2), used for every bound
 * value (AAD, HKDF info, MAC input):
 *
 * <pre>
 *   enc(label, f1, f2, …) = LP("eab1") ‖ LP(label) ‖ LP(f1) ‖ LP(f2) ‖ …      LP(x) = uint32be(len(x)) ‖ x
 * </pre>
 *
 * Integers are 8 bytes big-endian ({@link #u64}), booleans one byte, strings UTF-8 after NFC normalisation; an
 * absent field is an empty byte string ({@link #NONE}), never null. Must match the plugin byte for byte: the shared
 * test vectors (src/test/resources/backup-vectors/v1.json) pin it.
 */
public final class Enc {

    public static final byte[] NONE = new byte[0];

    private static final byte[] DOMAIN = "eab1".getBytes(StandardCharsets.US_ASCII);
    private static final BigInteger U64_MAX = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);

    private Enc() {
    }

    public static byte[] enc(String label, byte[]... fields) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        lp(out, DOMAIN);
        lp(out, utf8(label));
        for (byte[] f : fields) {
            lp(out, f);
        }
        return out.toByteArray();
    }

    private static void lp(ByteArrayOutputStream out, byte[] x) {
        out.writeBytes(ByteBuffer.allocate(4).putInt(x.length).array());
        out.writeBytes(x);
    }

    /** Unsigned 64-bit big-endian; a negative {@code long} is refused (every protocol integer is unsigned). */
    public static byte[] u64(long v) {
        if (v < 0) {
            throw new IllegalArgumentException("unsigned integer expected: " + v);
        }
        return ByteBuffer.allocate(8).putLong(v).array();
    }

    /** Unsigned 64-bit big-endian, full range (0 to 2^64 − 1). */
    public static byte[] u64(BigInteger v) {
        if (v.signum() < 0 || v.compareTo(U64_MAX) > 0) {
            throw new IllegalArgumentException("out of uint64 range: " + v);
        }
        return ByteBuffer.allocate(8).putLong(v.longValue()).array();
    }

    public static byte[] bool(boolean b) {
        return new byte[] {(byte) (b ? 1 : 0)};
    }

    public static byte[] utf8(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFC).getBytes(StandardCharsets.UTF_8);
    }
}
