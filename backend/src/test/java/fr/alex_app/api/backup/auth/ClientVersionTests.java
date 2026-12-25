package fr.alex_app.api.backup.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** X-Eactes-Client is read with a regular expression (AGENT.md: regex means tested). */
class ClientVersionTests {

    @Test
    void readsVersionAndFormats() {
        ClientVersion v = ClientVersion.parse("obsidian-plugin/0.12.3; formats=1-2");
        assertThat(v).isEqualTo(new ClientVersion("0.12.3", 1, 2));
        assertThat(ClientVersion.parse("obsidian-plugin/1.0.0-beta.2;formats=1-1")).isEqualTo(new ClientVersion("1.0.0", 1, 1));
        assertThat(ClientVersion.parse("  obsidian-plugin/2.0.0; formats=3-3  ")).isNotNull();
    }

    @Test
    void refusesAnythingElse() {
        assertThat(ClientVersion.parse(null)).isNull();
        assertThat(ClientVersion.parse("")).isNull();
        assertThat(ClientVersion.parse("curl/8.0")).isNull();
        assertThat(ClientVersion.parse("obsidian-plugin/0.2; formats=1-1")).isNull();
        assertThat(ClientVersion.parse("obsidian-plugin/0.2.0")).isNull();
        assertThat(ClientVersion.parse("obsidian-plugin/0.2.0; formats=2-1")).isNull();
        assertThat(ClientVersion.parse("obsidian-plugin/0.2.0; formats=0-1")).isNull();
        assertThat(ClientVersion.parse("other-plugin/0.2.0; formats=1-1")).isNull();
        assertThat(ClientVersion.parse("obsidian-plugin/0.2.0; formats=1-1\nX-Evil: 1")).isNull();
        assertThat(ClientVersion.parse("obsidian-plugin/0.2.0; formats=1-1" + " ".repeat(200))).isNull();
    }

    @Test
    void comparesVersionsNumerically() {
        ClientVersion v = new ClientVersion("0.10.0", 1, 1);
        assertThat(v.atLeast("0.9.9")).isTrue();
        assertThat(v.atLeast("0.10.0")).isTrue();
        assertThat(v.atLeast("0.10.1")).isFalse();
        assertThat(v.atLeast("1.0.0")).isFalse();
        assertThat(new ClientVersion("2.0.0", 1, 1).atLeast("1.99.99")).isTrue();
        assertThat(v.atLeast("0.0.0")).isTrue();
    }
}
