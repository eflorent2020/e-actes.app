package fr.alex_app.api.backup.crypto;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Body of a commit, the link of the authenticated journal (plugin's BACKUP-CRYPTO.md §7):
 *
 * <pre>
 *   body_n = enc("commit", vaultId, uint64(e), uint64(n), token_{n-1}, deviceId, uint64(entry count),
 *                then for each entry sorted by fileId: fileId, uint64(revision), deleted (1 byte),
 *                objectId (empty when deleted), SHA-256(meta))
 * </pre>
 *
 * The API cannot compute the token (it has no key) but rebuilds the body from what the device sends and stores, and
 * refuses a commit whose body does not cite exactly those entries ({@link #matches}).
 */
public final class CommitBody {

    /** One entry as the server sees it: visible fields plus the hash of the encrypted metadata. */
    public record Entry(byte[] fileId, long revision, boolean deleted, byte[] objectId, byte[] metaSha256) {
    }

    private CommitBody() {
    }

    public static byte[] build(byte[] vaultId, long epoch, long n, byte[] prevToken, byte[] deviceId, List<Entry> entries) {
        length(vaultId, 16, "vaultId");
        length(deviceId, 16, "deviceId");
        if (n < 1) {
            throw new IllegalArgumentException("commit numbers start at 1");
        }
        if (prevToken.length != 0) {
            length(prevToken, 32, "token");
        }
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparing(Entry::fileId, Arrays::compareUnsigned));
        List<byte[]> fields = new ArrayList<>(List.of(vaultId, Enc.u64(epoch), Enc.u64(n), prevToken, deviceId, Enc.u64(sorted.size())));
        for (int i = 0; i < sorted.size(); i++) {
            Entry e = sorted.get(i);
            if (i > 0 && Arrays.equals(sorted.get(i - 1).fileId(), e.fileId())) {
                throw new IllegalArgumentException("duplicate entry in a commit");
            }
            fields.addAll(entryFields(e));
        }
        return Enc.enc("commit", fields.toArray(byte[][]::new));
    }

    private static List<byte[]> entryFields(Entry e) {
        length(e.fileId(), 16, "fileId");
        length(e.metaSha256(), 32, "SHA-256(meta)");
        if (e.deleted() != (e.objectId() == null)) {
            throw new IllegalArgumentException("a deleted entry has no object, a present one has one");
        }
        byte[] objectId = e.deleted() ? Enc.NONE : length(e.objectId(), 16, "objectId");
        return List.of(e.fileId(), Enc.u64(e.revision()), Enc.bool(e.deleted()), objectId, e.metaSha256());
    }

    /** Constant-time comparison of the body a device sent with the one rebuilt from its entries. */
    public static boolean matches(byte[] sent, byte[] vaultId, long epoch, long n, byte[] prevToken, byte[] deviceId, List<Entry> entries) {
        return MessageDigest.isEqual(sent, build(vaultId, epoch, n, prevToken, deviceId, entries));
    }

    public static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] length(byte[] b, int n, String what) {
        if (b == null || b.length != n) {
            throw new IllegalArgumentException(what + ": " + n + " bytes expected");
        }
        return b;
    }
}
