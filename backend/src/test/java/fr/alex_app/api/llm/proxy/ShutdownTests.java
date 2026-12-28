package fr.alex_app.api.llm.proxy;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** §11.4: a deployment during a stream. */
class ShutdownTests {

    @Test
    void theStreamsEndTwentySecondsBeforeTheShutdownPhaseTimeout() {
        assertThat(LlmShutdown.abortAfter(Duration.ofMinutes(2))).isEqualTo(Duration.ofSeconds(100));
        assertThat(LlmShutdown.abortAfter(Duration.ofSeconds(10))).isEqualTo(Duration.ZERO);
    }

    @Test
    void stoppingDrainsAndStartingAgainServesNormally() throws Exception {
        LlmShutdown s = new LlmShutdown(Duration.ofSeconds(20)); // aborts at once
        s.start();
        s.stop();
        assertThat(s.draining()).isTrue();
        Thread.sleep(200);
        assertThat(s.aborting()).isTrue();
        s.start();
        assertThat(s.draining()).isFalse();
        assertThat(s.aborting()).isFalse();
    }

    @Test
    void aStreamStillOpenEndsWithServerRestartingAfterItsKeepAlives() throws Exception {
        PipedOutputStream provider = new PipedOutputStream();
        PipedInputStream upstream = new PipedInputStream(provider);
        AtomicInteger polls = new AtomicInteger();
        AtomicReference<SseRelay.Result> result = new AtomicReference<>();
        SseRelay relay = new SseRelay(upstream, false, Duration.ofMillis(20), Duration.ofMinutes(5), Duration.ofMinutes(2),
                Instant.now().plusSeconds(600), JsonMapper.builder().build(), Clock.systemUTC(), result::set,
                () -> polls.incrementAndGet() > 3);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        relay.writeTo(out);
        String sent = out.toString(StandardCharsets.UTF_8);
        assertThat(sent).contains(": keep-alive").contains("\"code\":\"server_restarting\"");
        assertThat(result.get().end()).isEqualTo(SseRelay.End.SERVER_RESTARTING);
        provider.close();
    }
}
