package fr.alex_app.api.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.nimbusds.jose.jwk.JWK;

import fr.alex_app.api.MutableClock;
import fr.alex_app.api.TestProperties;

class SigningKeysTests {

    final MutableClock clock = new MutableClock(Instant.parse("2026-12-21T10:00:00Z"));
    final SigningKeys keys = new SigningKeys(clock, TestProperties.get());

    @Test
    void keysArePublishedBeforeTheySignAndKeptUntilTheirLastTokenExpires() {
        String first = keys.signingKey().getKeyID();
        assertThat(kids()).containsExactly(first);

        clock.advance(Duration.ofHours(22).plusMinutes(59));
        keys.rotate();
        assertThat(kids()).containsExactly(first); // not yet: the next key appears 1 h ahead

        clock.advance(Duration.ofMinutes(1));
        keys.rotate();
        assertThat(kids()).hasSize(2);
        String second = kids().get(1);
        assertThat(keys.signingKey().getKeyID()).isEqualTo(first); // announced, not signing

        clock.advance(Duration.ofHours(1));
        keys.rotate();
        assertThat(keys.signingKey().getKeyID()).isEqualTo(second);
        assertThat(kids()).containsExactly(second, first); // the old key still verifies its last tokens

        clock.advance(Duration.ofMinutes(5)); // access token lifetime: + 1 min of skew still to go
        keys.rotate();
        assertThat(kids()).contains(first);
        clock.advance(Duration.ofMinutes(1));
        keys.rotate();
        assertThat(kids()).containsExactly(second);
    }

    @Test
    void onlyPublicHalvesArePublished() {
        clock.advance(Duration.ofHours(23));
        keys.rotate();
        assertThat(keys.publicJwks().getKeys()).hasSize(2).noneMatch(JWK::isPrivate);
        assertThat(keys.signingKey().isPrivate()).isTrue();
    }

    private List<String> kids() {
        return keys.publicJwks().getKeys().stream().map(JWK::getKeyID).toList();
    }
}
