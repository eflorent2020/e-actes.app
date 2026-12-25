package fr.alex_app.api.backup.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Recovery phrase encoding (plugin's BACKUP-CRYPTO.md §4.1): BIP-39 as an encoding only, 16 bytes of entropy to 12
 * words of the official French list (bip39-french.txt, NFD as published). Test scope; the server never sees it.
 */
final class Bip39 {

    static final List<String> FRENCH = load();
    private static final Map<String, Integer> BY_FOLDED = new HashMap<>();

    static {
        for (int i = 0; i < FRENCH.size(); i++) {
            BY_FOLDED.put(fold(FRENCH.get(i)), i);
        }
    }

    private Bip39() {
    }

    private static List<String> load() {
        try (InputStream in = Bip39.class.getResourceAsStream("/backup-vectors/bip39-french.txt")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return Arrays.stream(text.split("\n")).map(w -> Normalizer.normalize(w, Normalizer.Form.NFC)).toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String fold(String w) {
        return Normalizer.normalize(w, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    static List<Integer> indices(byte[] entropy) {
        int checksum = (Protocol.sha256(entropy)[0] & 0xff) >> 4;
        BigInteger bits = new BigInteger(1, entropy).shiftLeft(4).or(BigInteger.valueOf(checksum));
        List<Integer> out = new ArrayList<>();
        for (int i = 11; i >= 0; i--) {
            out.add(bits.shiftRight(11 * i).intValue() & 0x7ff);
        }
        return out;
    }

    /** Full words (any case, with or without accents) to entropy; unknown word or wrong checksum refused. */
    static byte[] entropy(String phrase) {
        String[] words = phrase.trim().split("[\\s,;-]+");
        if (words.length != 12) {
            throw new ProtocolException("BAD_MNEMONIC");
        }
        BigInteger bits = BigInteger.ZERO;
        for (String w : words) {
            Integer i = BY_FOLDED.get(fold(w));
            if (i == null) {
                throw new ProtocolException("UNKNOWN_WORD");
            }
            bits = bits.shiftLeft(11).or(BigInteger.valueOf(i));
        }
        byte[] raw = bits.shiftRight(4).toByteArray();
        byte[] entropy = new byte[16];
        System.arraycopy(raw, Math.max(0, raw.length - 16), entropy, Math.max(0, 16 - raw.length), Math.min(16, raw.length));
        if (!indices(entropy).equals(indicesOf(bits))) {
            throw new ProtocolException("BAD_CHECKSUM");
        }
        return entropy;
    }

    private static List<Integer> indicesOf(BigInteger bits) {
        List<Integer> out = new ArrayList<>();
        for (int i = 11; i >= 0; i--) {
            out.add(bits.shiftRight(11 * i).intValue() & 0x7ff);
        }
        return out;
    }
}
