package fr.alex_app.api.backup.crypto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The authenticated header of a keyring epoch (plugin's BACKUP-CRYPTO.md §4.3), read by the server:
 *
 * <pre>
 *   header_e = enc("keyring", vaultId, uint64(e), SHA-256(RecPub), uint64(device count),
 *                  then for each device sorted by deviceId: deviceId, SHA-256(DevPub))
 * </pre>
 *
 * The server cannot check the tag (HMAC under a key it never has): devices do. It only checks that a header it
 * stores describes the vault, epoch, recovery key and device keys it stores next to it, so that a buggy client is
 * refused early. deviceId is the device's OAuth grant id (16 bytes).
 */
public record KeyringHeader(byte[] vaultId, long epoch, byte[] recoveryPubSha256, List<Device> devices) {

    public record Device(byte[] deviceId, byte[] devicePubSha256) {
    }

    public static KeyringHeader parse(byte[] header) {
        List<byte[]> f = Enc.decode("keyring", header);
        if (f.size() < 4) {
            throw new IllegalArgumentException("keyring header too short");
        }
        long count = Enc.readU64(f.get(3));
        if (f.size() != 4 + 2 * count) {
            throw new IllegalArgumentException("keyring header: device count does not match");
        }
        List<Device> devices = new ArrayList<>();
        for (int i = 4; i < f.size(); i += 2) {
            Device d = new Device(length(f.get(i), 16), length(f.get(i + 1), 32));
            if (!devices.isEmpty() && Arrays.compareUnsigned(devices.getLast().deviceId(), d.deviceId()) >= 0) {
                throw new IllegalArgumentException("keyring header: devices not sorted or duplicated");
            }
            devices.add(d);
        }
        return new KeyringHeader(length(f.get(0), 16), Enc.readU64(f.get(1)), length(f.get(2), 32), List.copyOf(devices));
    }

    private static byte[] length(byte[] b, int n) {
        if (b.length != n) {
            throw new IllegalArgumentException("keyring header: field of " + n + " bytes expected");
        }
        return b;
    }
}
