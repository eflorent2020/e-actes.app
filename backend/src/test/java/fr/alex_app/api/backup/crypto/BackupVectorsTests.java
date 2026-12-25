package fr.alex_app.api.backup.crypto;

import static fr.alex_app.api.backup.crypto.Enc.enc;
import static fr.alex_app.api.backup.crypto.Enc.u64;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared vectors of the backup protocol (plugin's BACKUP-CRYPTO.md §11.1), produced by an independent generator in
 * the plugin repository (scripts/backup-vectors.mjs, node:crypto). This copy must stay identical to the plugin's
 * test/fixtures/backup-vectors-v1.json (checked by CI). Every output is reproduced byte for byte in Java; every
 * negative vector is refused.
 */
class BackupVectorsTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final JsonNode V = load();
    private static final byte[] VAULT = h(V.get("common").get("vaultId"));

    private static JsonNode load() {
        try (InputStream in = BackupVectorsTests.class.getResourceAsStream("/backup-vectors/v1.json")) {
            return JsonMapper.builder().build().readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] h(JsonNode n) {
        return HEX.parseHex(n.asString());
    }

    private static String hx(byte[] b) {
        return HEX.formatHex(b);
    }

    private static long l(JsonNode n) {
        return Long.parseLong(n.asString());
    }

    private static BigInteger big(JsonNode n) {
        return new BigInteger(n.asString());
    }

    private static void refused(Executable e, String code) {
        assertThatThrownBy(e::execute).isInstanceOfSatisfying(ProtocolException.class, x -> {
            if (code != null) {
                assertThat(x.code()).isEqualTo(code);
            }
        });
    }

    // ---------- encodings ----------

    @Test
    void lengthPrefixedEncodingAndUint64MatchThePlugin() {
        for (JsonNode c : V.get("enc")) {
            List<byte[]> fields = new ArrayList<>();
            c.get("fields").forEach(f -> fields.add(h(f)));
            assertThat(hx(enc(c.get("label").asString(), fields.toArray(byte[][]::new)))).isEqualTo(c.get("out").asString());
        }
        for (JsonNode c : V.get("u64")) {
            assertThat(hx(u64(big(c.get("n"))))).isEqualTo(c.get("out").asString());
        }
        assertThatThrownBy(() -> u64(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> u64(BigInteger.ONE.shiftLeft(64))).isInstanceOf(IllegalArgumentException.class);
    }

    private static Object typed(JsonNode x) {
        JsonNode v = x.get("v");
        return switch (x.get("t").asString()) {
            case "uint", "nint" -> big(v);
            case "bytes" -> h(v);
            case "text" -> v.asString();
            case "bool" -> v.asBoolean();
            case "null" -> null;
            case "array" -> {
                List<Object> l = new ArrayList<>();
                v.forEach(e -> l.add(typed(e)));
                yield l;
            }
            default -> {
                Map<Integer, Object> m = new LinkedHashMap<>();
                v.forEach(e -> m.put(e.get(0).asInt(), typed(e.get(1))));
                yield m;
            }
        };
    }

    @Test
    void cborProfileEncodesDecodesAndRefusesNonCanonicalInput() {
        for (JsonNode c : V.get("cbor")) {
            byte[] expected = h(c.get("hex"));
            assertThat(hx(Cbor.encode(typed(c.get("value"))))).as(c.get("value").toString()).isEqualTo(hx(expected));
            assertThat(Cbor.encode(Cbor.decode(expected))).isEqualTo(expected);
        }
        for (JsonNode c : V.get("cborNegative")) {
            refused(() -> Cbor.decode(h(c.get("hex"))), null);
        }
    }

    // ---------- keys ----------

    @Test
    void hkdfPerLabelAndDerivedKeysMatchThePlugin() throws GeneralSecurityException {
        for (JsonNode c : V.get("epochKeys")) {
            for (var e : c.get("keys").properties()) {
                assertThat(hx(Protocol.epochKey(h(c.get("mk")), VAULT, l(c.get("epoch")), e.getKey()))).as(e.getKey()).isEqualTo(e.getValue().asString());
            }
        }
        JsonNode cmp = V.get("compareKey");
        assertThat(hx(Protocol.epochKey(h(cmp.get("mk0")), VAULT, 0, "compare"))).isEqualTo(cmp.get("out").asString());
        JsonNode o = V.get("objectKey");
        assertThat(hx(Protocol.objectKey(h(o.get("kContent")), VAULT, l(o.get("epoch")), h(o.get("objectId"))))).isEqualTo(o.get("out").asString());
        JsonNode en = V.get("entryKey");
        assertThat(hx(Protocol.entryKey(h(en.get("kMeta")), VAULT, l(en.get("epoch")), h(en.get("fileId"))))).isEqualTo(en.get("out").asString());
        JsonNode mac = V.get("contentMac");
        assertThat(hx(Protocol.hmac(h(mac.get("kCmp")), h(mac.get("content"))))).isEqualTo(mac.get("out").asString());
    }

    // ---------- recovery phrase ----------

    @Test
    void frenchWordlistIsTheOfficialOneWithUniqueFourLetterPrefixes() {
        assertThat(Bip39.FRENCH).hasSize(2048);
        assertThat(Bip39.FRENCH.stream().map(w -> Bip39.fold(w).substring(0, 4)).distinct().count()).isEqualTo(2048);
    }

    @Test
    void recoveryPhraseEncodingMatchesOfficialAndFrenchVectors() {
        for (JsonNode c : V.get("bip39")) {
            List<Integer> idx = Bip39.indices(h(c.get("entropy")));
            List<Integer> expected = new ArrayList<>();
            c.get("indices").forEach(i -> expected.add(i.asInt()));
            assertThat(idx).isEqualTo(expected);
            assertThat(String.join(" ", idx.stream().map(Bip39.FRENCH::get).toList())).isEqualTo(c.get("french").asString());
            assertThat(hx(Bip39.entropy(c.get("french").asString()))).isEqualTo(c.get("entropy").asString());
        }
        JsonNode full = V.get("bip39Input").get(1);
        assertThat(hx(Bip39.entropy(full.get("typed").asString()))).isEqualTo(full.get("entropy").asString());
        refused(() -> Bip39.entropy(V.get("bip39Negative").get(0).get("typed").asString()), "BAD_CHECKSUM");
        refused(() -> Bip39.entropy(V.get("bip39Negative").get(1).get("typed").asString()), "UNKNOWN_WORD");
        refused(() -> Bip39.entropy(V.get("bip39Negative").get(3).get("typed").asString()), "BAD_MNEMONIC");
    }

    @Test
    void recoveryKeyScalarAndPublicKeyMatchThePlugin() throws GeneralSecurityException {
        JsonNode r = V.get("recovery");
        Protocol.Recovery rec = Protocol.recovery(h(r.get("entropy")), VAULT);
        assertThat(rec.counter()).isEqualTo(r.get("counter").asInt());
        assertThat(hx(rec.d())).isEqualTo(r.get("d").asString());
        assertThat(hx(Protocol.publicOf(rec.d()))).isEqualTo(r.get("pub").asString());
        for (JsonNode c : V.get("pickScalar")) {
            List<byte[]> candidates = new ArrayList<>();
            c.get("candidates").forEach(x -> candidates.add(h(x)));
            assertThat(Protocol.pickScalar(candidates)).as(c.get("note").asString()).isEqualTo(c.get("counter").asInt());
        }
        JsonNode common = V.get("common");
        assertThat(hx(Protocol.publicOf(h(common.get("devAScalar"))))).isEqualTo(common.get("devAPub").asString());
        assertThat(hx(Protocol.publicOf(h(common.get("devBScalar"))))).isEqualTo(common.get("devBPub").asString());
    }

    // ---------- envelopes and keyring ----------

    @Test
    void eciesEnvelopesAreIdenticalAndOpen() throws GeneralSecurityException {
        for (JsonNode c : V.get("ecies")) {
            byte[] env = Protocol.wrap(h(c.get("recipientPub")), h(c.get("message")), h(c.get("ctx")), h(c.get("ephScalar")), h(c.get("nonce")));
            assertThat(hx(env)).as(c.get("name").asString()).isEqualTo(c.get("env").asString());
            assertThat(hx(Protocol.unwrap(h(c.get("recipientScalar")), env, h(c.get("ctx"))))).isEqualTo(c.get("message").asString());
        }
        JsonNode n = V.get("negatives").get("eciesCtx");
        refused(() -> Protocol.unwrap(h(n.get("recipientScalar")), h(n.get("env")), h(n.get("ctx"))), "DECRYPT_FAILED");
    }

    @Test
    void keyringHeaderTagAndPreviousKeyMatchAndSubstitutionIsDetected() throws GeneralSecurityException {
        for (JsonNode c : V.get("keyring")) {
            List<Protocol.Device> devices = new ArrayList<>();
            c.get("devices").forEach(d -> devices.add(new Protocol.Device(h(d.get("deviceId")), h(d.get("pub")))));
            byte[] header = Protocol.keyringHeader(VAULT, l(c.get("epoch")), h(c.get("recPub")), devices);
            assertThat(hx(header)).isEqualTo(c.get("header").asString());
            assertThat(hx(Protocol.hmac(h(c.get("kCert")), header))).isEqualTo(c.get("tag").asString());
        }
        JsonNode s = V.get("negatives").get("keyringTagSubstitutedRecPub");
        assertThat(Protocol.equal(Protocol.hmac(h(s.get("kCert")), h(s.get("header"))), h(s.get("tag")))).isFalse();
        JsonNode p = V.get("prev");
        byte[] sealed = Protocol.sealPrevious(h(p.get("kRing")), VAULT, l(p.get("epoch")), h(p.get("previousMk")), h(p.get("nonce")));
        assertThat(hx(sealed)).isEqualTo(p.get("out").asString());
    }

    // ---------- objects and metadata ----------

    @Test
    void objectsAreIdenticalAndAlterationsAreRefused() throws GeneralSecurityException {
        byte[] kCmp = h(V.get("compareKey").get("out"));
        for (JsonNode c : V.get("objects")) {
            byte[] blob = Protocol.encryptObject(h(c.get("kContent")), VAULT, l(c.get("epoch")), h(c.get("objectId")), h(c.get("clear")), h(c.get("nonce")));
            assertThat(hx(blob)).isEqualTo(c.get("blob").asString());
            assertThat(hx(Protocol.sha256(blob))).isEqualTo(c.get("blobSha256").asString());
            byte[] clear = Protocol.decryptObject(h(c.get("kContent")), VAULT, h(c.get("objectId")), l(c.get("epoch")), blob);
            assertThat(clear[0]).as(c.get("note").asString()).isEqualTo((byte) c.get("codec").asInt());
            assertThat(hx(Protocol.unpack(clear, l(c.get("size")), kCmp, h(c.get("contentMac"))))).isEqualTo(c.get("content").asString());
        }
        for (JsonNode c : V.get("contentNegative")) {
            refused(() -> Protocol.unpack(h(c.get("clear")), l(c.get("size")), kCmp, h(c.get("contentMac"))),
                    c.get("code").isNull() ? null : c.get("code").asString());
        }
        JsonNode o = V.get("objects").get(0);
        JsonNode n = V.get("negatives");
        byte[] k = h(o.get("kContent"));
        byte[] id = h(o.get("objectId"));
        refused(() -> Protocol.decryptObject(k, VAULT, id, 0, h(n.get("objectVersion"))), "UNKNOWN_VERSION");
        refused(() -> Protocol.decryptObject(k, VAULT, id, 0, h(n.get("objectSuite"))), "UNKNOWN_VERSION");
        refused(() -> Protocol.decryptObject(k, VAULT, id, 0, h(n.get("objectCiphertext"))), "DECRYPT_FAILED");
        refused(() -> Protocol.decryptObject(k, VAULT, h(n.get("objectWrongId").get("expectedObjectId")), 0, h(o.get("blob"))), "OBJECT_MISMATCH");
        refused(() -> Protocol.decryptObject(k, VAULT, id, 1, h(o.get("blob"))), "OBJECT_MISMATCH");
    }

    @Test
    void metadataIsIdenticalAndBoundToTheVisibleFields() throws GeneralSecurityException {
        for (JsonNode c : V.get("meta")) {
            JsonNode p = c.get("plain");
            byte[] cbor = h(c.get("cbor"));
            assertThat(Cbor.encode(Cbor.decode(cbor))).isEqualTo(cbor);
            byte[] fileId = h(p.get("fileId"));
            byte[] meta = Protocol.encryptMeta(h(c.get("kMeta")), VAULT, l(p.get("epoch")), fileId, big(p.get("revision")), big(p.get("commit")), cbor, h(c.get("nonce")));
            assertThat(hx(meta)).isEqualTo(c.get("out").asString());
            Map<Integer, Object> fields = Protocol.decryptMeta(h(c.get("kMeta")), VAULT, l(p.get("epoch")), fileId, big(p.get("revision")), big(p.get("commit")), meta);
            assertThat(fields.get(10)).isEqualTo(p.get("path").asString());
            assertThat(fields.get(6)).isEqualTo(p.get("deleted").asBoolean());
        }
        JsonNode c = V.get("meta").get(0);
        JsonNode p = c.get("plain");
        byte[] fileId = h(p.get("fileId"));
        BigInteger tampered = big(V.get("negatives").get("metaRevisionTampered").get("visibleRevision"));
        refused(() -> Protocol.decryptMeta(h(c.get("kMeta")), VAULT, 0, fileId, tampered, big(p.get("commit")), h(c.get("out"))), "DECRYPT_FAILED");
    }

    // ---------- chain (production code: CommitBody) ----------

    private static List<CommitBody.Entry> entries(JsonNode c) {
        List<CommitBody.Entry> out = new ArrayList<>();
        for (JsonNode e : c.get("entries")) {
            byte[] objectId = e.get("objectId").isNull() ? null : h(e.get("objectId"));
            out.add(new CommitBody.Entry(h(e.get("fileId")), l(e.get("revision")), e.get("deleted").asBoolean(), objectId, Protocol.sha256(h(e.get("meta")))));
        }
        return out;
    }

    private static byte[] body(JsonNode c) {
        return CommitBody.build(VAULT, l(c.get("epoch")), l(c.get("n")), h(c.get("prevToken")), h(c.get("deviceId")), entries(c));
    }

    @Test
    void commitBodiesAndTokensMatchAndTheChainHolds() throws GeneralSecurityException {
        byte[] previous = new byte[0];
        for (JsonNode c : V.get("chain")) {
            byte[] body = body(c);
            assertThat(hx(body)).as("commit " + c.get("n").asString()).isEqualTo(c.get("body").asString());
            assertThat(hx(Protocol.hmac(h(V.get("chainKeys").get(c.get("epoch").asString())), body))).isEqualTo(c.get("token").asString());
            assertThat(hx(h(c.get("prevToken")))).isEqualTo(hx(previous));
            previous = h(c.get("token"));
            assertThat(CommitBody.matches(h(c.get("body")), VAULT, l(c.get("epoch")), l(c.get("n")), h(c.get("prevToken")), h(c.get("deviceId")), entries(c))).isTrue();
        }
    }

    @Test
    void theServerRefusesABodyThatDoesNotCiteTheSentEntries() {
        JsonNode c = V.get("chain").get(1);
        List<CommitBody.Entry> sent = entries(c);
        byte[] claimed = h(c.get("body"));
        List<CommitBody.Entry> other = List.of(sent.get(0));
        assertThat(CommitBody.matches(claimed, VAULT, 0, 2, h(c.get("prevToken")), h(c.get("deviceId")), other)).isFalse();
        assertThat(CommitBody.matches(claimed, VAULT, 0, 3, h(c.get("prevToken")), h(c.get("deviceId")), sent)).isFalse();
        JsonNode wrong = V.get("negatives").get("chainWrongPrevToken");
        assertThat(CommitBody.matches(claimed, VAULT, 0, 2, h(wrong.get("prevToken")), h(c.get("deviceId")), sent)).isFalse();
        CommitBody.Entry e = sent.get(0);
        assertThatThrownBy(() -> CommitBody.build(VAULT, 0, 2, h(c.get("prevToken")), h(c.get("deviceId")), List.of(e, e)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CommitBody.build(VAULT, 0, 0, new byte[0], h(c.get("deviceId")), sent)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void forgedChainTokenIsDetected() throws GeneralSecurityException {
        JsonNode f = V.get("negatives").get("chainForgedToken");
        byte[] expected = Protocol.hmac(h(V.get("chainKeys").get("0")), body(f));
        assertThat(Protocol.equal(expected, h(f.get("token")))).isFalse();
    }

    // ---------- pairing ----------

    @Test
    void pairingKeyAndTagMatchAndAWrongCodeFails() throws GeneralSecurityException {
        JsonNode p = V.get("pairing");
        byte[] vid = h(p.get("vaultId"));
        byte[] rid = h(p.get("requestId"));
        String code = p.get("code").asString();
        assertThat(hx(Protocol.pairingKey(code, vid, rid))).isEqualTo(p.get("kPair").asString());
        byte[] tag = Protocol.pairingTag(code, vid, rid, h(p.get("deviceId")), h(p.get("devPub")));
        assertThat(hx(tag)).isEqualTo(p.get("tag").asString());
        for (JsonNode t : p.get("typed")) {
            assertThat(Protocol.normalizePairingCode(t.asString())).isEqualTo(code.replace("-", ""));
        }
        JsonNode neg = V.get("pairingNegative");
        assertThat(Protocol.pairingTag(neg.get(0).get("code").asString(), vid, rid, h(p.get("deviceId")), h(p.get("devPub")))).isNotEqualTo(tag);
        refused(() -> Protocol.normalizePairingCode(neg.get(1).get("code").asString()), "BAD_PAIRING_CODE");
        refused(() -> Protocol.normalizePairingCode(neg.get(2).get("code").asString()), "BAD_PAIRING_CODE");
    }
}
