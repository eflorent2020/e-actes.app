package fr.alex_app.api.backup.crypto;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CBOR profile of the backup protocol (plugin's BACKUP-CRYPTO.md §2), test side: the server never decrypts metadata,
 * so only the tests need it, to check the shared vectors in a second language.
 *
 * <p>Values: {@link BigInteger} (integers), {@code byte[]}, {@link String} (NFC), {@link Boolean}, {@code null},
 * {@link List}, {@code Map<Integer, Object>} (keys 0 to 23, ascending). Floats, tags, indefinite lengths and other
 * simple values are refused; decoding re-encodes and compares byte for byte.
 */
final class Cbor {

    private static final BigInteger U64_MAX = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);
    private static final int MAX_DEPTH = 16;

    private Cbor() {
    }

    static byte[] encode(Object v) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        encode(out, v, 0);
        return out.toByteArray();
    }

    private static void head(ByteArrayOutputStream out, int major, BigInteger v) {
        int m = major << 5;
        long l = v.longValue();
        if (v.compareTo(BigInteger.valueOf(24)) < 0) {
            out.write(m | (int) l);
        } else if (v.compareTo(BigInteger.valueOf(0x100)) < 0) {
            out.write(m | 24);
            out.write((int) l);
        } else if (v.compareTo(BigInteger.valueOf(0x10000)) < 0) {
            out.write(m | 25);
            out.writeBytes(ByteBuffer.allocate(2).putShort((short) l).array());
        } else if (v.compareTo(BigInteger.ONE.shiftLeft(32)) < 0) {
            out.write(m | 26);
            out.writeBytes(ByteBuffer.allocate(4).putInt((int) l).array());
        } else {
            out.write(m | 27);
            out.writeBytes(ByteBuffer.allocate(8).putLong(l).array());
        }
    }

    @SuppressWarnings("unchecked")
    private static void encode(ByteArrayOutputStream out, Object v, int depth) {
        if (depth > MAX_DEPTH) {
            throw new ProtocolException("CBOR_DEPTH");
        }
        switch (v) {
            case null -> out.write(0xf6);
            case Boolean b -> out.write(b ? 0xf5 : 0xf4);
            case BigInteger i -> encodeInt(out, i);
            case byte[] b -> {
                head(out, 2, BigInteger.valueOf(b.length));
                out.writeBytes(b);
            }
            case String s -> {
                if (!Normalizer.isNormalized(s, Normalizer.Form.NFC)) {
                    throw new ProtocolException("CBOR_NOT_NFC");
                }
                byte[] b = s.getBytes(StandardCharsets.UTF_8);
                head(out, 3, BigInteger.valueOf(b.length));
                out.writeBytes(b);
            }
            case List<?> l -> {
                head(out, 4, BigInteger.valueOf(l.size()));
                l.forEach(x -> encode(out, x, depth + 1));
            }
            case Map<?, ?> m -> encodeMap(out, (Map<Integer, Object>) m, depth);
            default -> throw new ProtocolException("CBOR_TYPE");
        }
    }

    private static void encodeInt(ByteArrayOutputStream out, BigInteger i) {
        BigInteger arg = i.signum() >= 0 ? i : i.negate().subtract(BigInteger.ONE);
        if (arg.compareTo(U64_MAX) > 0) {
            throw new ProtocolException("CBOR_RANGE");
        }
        head(out, i.signum() >= 0 ? 0 : 1, arg);
    }

    private static void encodeMap(ByteArrayOutputStream out, Map<Integer, Object> m, int depth) {
        head(out, 5, BigInteger.valueOf(m.size()));
        int previous = -1;
        for (Map.Entry<Integer, Object> e : m.entrySet()) {
            int k = e.getKey();
            if (k < 0 || k > 23 || k <= previous) {
                throw new ProtocolException("CBOR_KEY");
            }
            previous = k;
            head(out, 0, BigInteger.valueOf(k));
            encode(out, e.getValue(), depth + 1);
        }
    }

    /** Strict decoding: anything the encoder would not reproduce byte for byte is refused. */
    static Object decode(byte[] b) {
        Reader r = new Reader(b);
        Object v = r.value(0);
        if (r.pos != b.length) {
            throw new ProtocolException("CBOR_TRAILING");
        }
        if (!Arrays.equals(encode(v), b)) {
            throw new ProtocolException("CBOR_NOT_CANONICAL");
        }
        return v;
    }

    private static final class Reader {
        private final byte[] b;
        private int pos;

        Reader(byte[] b) {
            this.b = b;
        }

        private byte[] take(long n) {
            if (n > b.length - pos) {
                throw new ProtocolException("CBOR_TRUNCATED");
            }
            byte[] out = Arrays.copyOfRange(b, pos, pos + (int) n);
            pos += (int) n;
            return out;
        }

        private BigInteger arg(int ai) {
            if (ai < 24) {
                return BigInteger.valueOf(ai);
            }
            int n = switch (ai) {
                case 24 -> 1;
                case 25 -> 2;
                case 26 -> 4;
                case 27 -> 8;
                case 31 -> throw new ProtocolException("CBOR_INDEFINITE");
                default -> throw new ProtocolException("CBOR_RESERVED");
            };
            return new BigInteger(1, take(n));
        }

        private int length(int ai) {
            BigInteger n = arg(ai);
            if (n.compareTo(BigInteger.valueOf(b.length - pos)) > 0) {
                throw new ProtocolException("CBOR_TRUNCATED");
            }
            return n.intValue();
        }

        Object value(int depth) {
            if (depth > MAX_DEPTH) {
                throw new ProtocolException("CBOR_DEPTH");
            }
            int ib = take(1)[0] & 0xff;
            int ai = ib & 0x1f;
            return switch (ib >> 5) {
                case 0 -> arg(ai);
                case 1 -> arg(ai).negate().subtract(BigInteger.ONE);
                case 2 -> take(length(ai));
                case 3 -> text(take(length(ai)));
                case 4 -> array(length(ai), depth);
                case 5 -> map(length(ai), depth);
                case 6 -> throw new ProtocolException("CBOR_TAG");
                default -> simple(ai);
            };
        }

        private List<Object> array(int n, int depth) {
            List<Object> l = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                l.add(value(depth + 1));
            }
            return l;
        }

        private Map<Integer, Object> map(int n, int depth) {
            Map<Integer, Object> m = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                if (!(value(depth + 1) instanceof BigInteger k) || k.signum() < 0 || k.compareTo(BigInteger.valueOf(23)) > 0) {
                    throw new ProtocolException("CBOR_KEY");
                }
                if (m.containsKey(k.intValue())) {
                    throw new ProtocolException("CBOR_DUPLICATE_KEY");
                }
                m.put(k.intValue(), value(depth + 1));
            }
            return m;
        }

        private static Object simple(int ai) {
            return switch (ai) {
                case 20 -> Boolean.FALSE;
                case 21 -> Boolean.TRUE;
                case 22 -> null;
                case 25, 26, 27 -> throw new ProtocolException("CBOR_FLOAT");
                default -> throw new ProtocolException("CBOR_SIMPLE");
            };
        }

        private static String text(byte[] raw) {
            try {
                return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
            } catch (CharacterCodingException e) {
                throw new ProtocolException("BAD_UTF8");
            }
        }
    }
}
