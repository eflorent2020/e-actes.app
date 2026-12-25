package fr.alex_app.api.backup.crypto;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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

    /**
     * Reads back {@code enc(label, f1, f2, …)}: the fields, or an exception if the bytes are not exactly that label
     * followed by well-formed length-prefixed fields (truncated, trailing bytes, other domain or label).
     */
    public static List<byte[]> decode(String label, byte[] encoded) {
        List<byte[]> parts = new ArrayList<>();
        int pos = 0;
        while (pos < encoded.length) {
            if (encoded.length - pos < 4) {
                throw new IllegalArgumentException("truncated length");
            }
            int len = ByteBuffer.wrap(encoded, pos, 4).getInt();
            pos += 4;
            if (len < 0 || len > encoded.length - pos) {
                throw new IllegalArgumentException("truncated field");
            }
            parts.add(Arrays.copyOfRange(encoded, pos, pos + len));
            pos += len;
        }
        if (parts.size() < 2 || !Arrays.equals(parts.get(0), DOMAIN) || !Arrays.equals(parts.get(1), utf8(label))) {
            throw new IllegalArgumentException("not an enc(\"" + label + "\", …) value");
        }
        return parts.subList(2, parts.size());
    }

    /** An 8-byte field read back as an unsigned value that fits a {@code long}. */
    public static long readU64(byte[] field) {
        if (field.length != 8 || field[0] < 0) {
            throw new IllegalArgumentException("uint64 field expected");
        }
        return ByteBuffer.wrap(field).getLong();
    }

    public static byte[] utf8(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFC).getBytes(StandardCharsets.UTF_8);
    }
}
