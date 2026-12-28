package fr.alex_app.api.llm.proxy;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * A deployment during a stream (CONCEPTION-model-router.md §11.4). Stopped before the web server's graceful
 * shutdown (higher phase), without blocking it: new chat requests are refused (503 `server_restarting`, retryable),
 * the streams in flight keep going; 20 s before the shutdown phase's timeout, those still open end with a last
 * `server_restarting` error event (billed as estimated) so that the server stops cleanly within
 * `stop_grace_period`.
 */
@Component
public class LlmShutdown implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(LlmShutdown.class);

    private final AtomicBoolean draining = new AtomicBoolean();
    private final AtomicBoolean aborting = new AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicLong generation = new java.util.concurrent.atomic.AtomicLong();
    private final Duration abortAfter;
    private volatile boolean running;

    public LlmShutdown(@Value("${spring.lifecycle.timeout-per-shutdown-phase:2m}") Duration phaseTimeout) {
        this.abortAfter = abortAfter(phaseTimeout);
    }

    /** (pure, tested) */
    static Duration abortAfter(Duration phaseTimeout) {
        Duration d = phaseTimeout.minusSeconds(20);
        return d.isNegative() ? Duration.ZERO : d;
    }

    public boolean draining() {
        return draining.get();
    }

    public boolean aborting() {
        return aborting.get();
    }

    /** Started again (a context restarted, a paused test context resumed): serving normally. */
    @Override
    public void start() {
        generation.incrementAndGet();
        draining.set(false);
        aborting.set(false);
        running = true;
    }

    @Override
    public void stop() {
        stop(() -> { });
    }

    @Override
    public void stop(Runnable callback) {
        draining.set(true);
        running = false;
        long stoppedAt = generation.get();
        Thread.ofVirtual().name("llm-shutdown").start(() -> {
            try {
                Thread.sleep(abortAfter);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (generation.get() == stoppedAt) {
                log.info("llm: ending the streams still open (server restarting)");
                aborting.set(true);
            }
        });
        callback.run();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE; // before the web server's graceful shutdown
    }
}
