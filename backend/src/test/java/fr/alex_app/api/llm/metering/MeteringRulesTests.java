package fr.alex_app.api.llm.metering;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class MeteringRulesTests {

    @Test
    void thresholdsCrossedOnceAndInOrder() {
        assertThat(LlmAlerts.crossed(List.of(80, 100), 1000, 0, 790)).isEmpty();
        assertThat(LlmAlerts.crossed(List.of(80, 100), 1000, 0, 800)).containsExactly(80);
        assertThat(LlmAlerts.crossed(List.of(100, 80), 1000, 790, 1000)).containsExactly(80, 100);
        assertThat(LlmAlerts.crossed(List.of(80, 100), 1000, 850, 900)).isEmpty();
        assertThat(LlmAlerts.euros(1_234_567)).isEqualTo("1,23");
    }

    @Test
    void periodsAreCalendarMonthsInParis() {
        // 31 December 23:30 UTC is already January in Paris
        UsageMeter.Period p = UsageMeter.Period.calendar(Instant.parse("2026-12-31T23:30:00Z"));
        assertThat(p.start()).isEqualTo(Instant.parse("2026-12-31T23:00:00Z"));
        assertThat(p.end()).isEqualTo(Instant.parse("2027-01-31T23:00:00Z"));
        UsageMeter.Period july = UsageMeter.Period.calendar(Instant.parse("2027-07-15T12:00:00Z"));
        assertThat(july.start()).isEqualTo(Instant.parse("2027-06-30T22:00:00Z"));
    }
}
