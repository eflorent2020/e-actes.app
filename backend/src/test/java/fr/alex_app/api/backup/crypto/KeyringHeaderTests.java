package fr.alex_app.api.backup.crypto;

import static fr.alex_app.api.backup.crypto.Enc.enc;
import static fr.alex_app.api.backup.crypto.Enc.u64;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The server's reading of a keyring header (Enc.decode, KeyringHeader.parse), against the shared vectors. */
class KeyringHeaderTests {

    @Test
    void readsTheVectorHeaders() throws Exception {
        JsonNode v;
        try (var in = getClass().getResourceAsStream("/backup-vectors/v1.json")) {
            v = JsonMapper.builder().build().readTree(in);
        }
        java.util.HexFormat hex = java.util.HexFormat.of();
        for (JsonNode k : v.get("keyring")) {
            KeyringHeader h = KeyringHeader.parse(hex.parseHex(k.get("header").asString()));
            assertThat(hex.formatHex(h.vaultId())).isEqualTo(v.get("common").get("vaultId").asString());
            assertThat(h.epoch()).isEqualTo(Long.parseLong(k.get("epoch").asString()));
            assertThat(h.recoveryPubSha256()).isEqualTo(CommitBody.sha256(hex.parseHex(k.get("recPub").asString())));
            assertThat(h.devices()).hasSize(k.get("devices").size());
        }
    }

    @Test
    void refusesMalformedHeaders() {
        byte[] id = new byte[16];
        byte[] other = new byte[16];
        other[15] = 1;
        byte[] h32 = new byte[32];
        // wrong label, truncated, trailing byte, count mismatch, unsorted devices, short field
        assertThatThrownBy(() -> KeyringHeader.parse(enc("commit", id, u64(0), h32, u64(0)))).isInstanceOf(IllegalArgumentException.class);
        byte[] ok = enc("keyring", id, u64(0), h32, u64(0));
        assertThat(KeyringHeader.parse(ok).devices()).isEmpty();
        assertThatThrownBy(() -> KeyringHeader.parse(Arrays.copyOf(ok, ok.length - 1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeyringHeader.parse(Arrays.copyOf(ok, ok.length + 1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeyringHeader.parse(enc("keyring", id, u64(0), h32, u64(1)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeyringHeader.parse(enc("keyring", id, u64(0), h32, u64(2), other, h32, id, h32)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeyringHeader.parse(enc("keyring", id, u64(0), h32, u64(1), new byte[15], h32)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(KeyringHeader.parse(enc("keyring", id, u64(0), h32, u64(2), id, h32, other, h32)).devices()).hasSize(2);
    }
}
