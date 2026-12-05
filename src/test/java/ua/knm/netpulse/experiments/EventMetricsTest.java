package ua.knm.netpulse.experiments;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class EventMetricsTest {

    final Instant t0 = Instant.parse("2026-12-01T00:00:00Z");
    final EventMetrics m = new EventMetrics(Duration.ofMinutes(30));

    Interval iv(String e, int s, int en) {
        return new Interval(e, t0.plusSeconds(s * 60L), t0.plusSeconds(en * 60L), "x", "");
    }

    @Test
    void computesPrecisionRecallF1DelayIou() {
        List<Interval> gt = List.of(iv("UA", 100, 200), iv("UA-30", 500, 600), iv("AS1", 1000, 1100));
        List<Interval> pred = List.of(iv("UA", 110, 210), iv("UA-30", 480, 600), iv("UA-46", 0, 50), iv("UA", 5000, 5100));
        MetricsResult r = m.evaluate(pred, gt, t0, t0.plus(Duration.ofDays(7)));
        assertThat(r.predicted()).isEqualTo(4);
        assertThat(r.truePositives()).isEqualTo(2);
        assertThat(r.precision()).isEqualTo(0.5);
        assertThat(r.recall()).isCloseTo(2.0 / 3, within(1e-9));
        assertThat(r.f1()).isCloseTo(4.0 / 7, within(1e-9));
        assertThat(r.medianDelayMinutes()).isEqualTo(-5); // median(10, -20)
        assertThat(r.meanIou()).isCloseTo((90.0 / 110 + 100.0 / 120) / 2, within(1e-9));
        assertThat(r.falseAlarmsPerWeek()).isCloseTo(2, within(1e-9));
        assertThat(r.csv()).startsWith("4,3,2,2,");
        assertThat(MetricsResult.csvHeader()).contains("f1");
    }

    @Test
    void ignoredPredictionsAreNeitherTpNorFalseAlarms() {
        List<Interval> gt = List.of(iv("UA", 100, 200));
        List<Interval> pred = List.of(iv("UA", 100, 200), iv("UA", 3000, 3100));
        MetricsResult r = m.evaluate(pred, gt, t0, t0.plus(Duration.ofDays(7)), List.of(iv("UA", 3000, 3050)));
        assertThat(r.predicted()).isEqualTo(1);
        assertThat(r.precision()).isEqualTo(1.0);
    }

    @Test
    void emptyInputs() {
        MetricsResult r = m.evaluate(List.of(), List.of(), t0, t0.plus(Duration.ofDays(1)));
        assertThat(r.f1()).isZero();
        assertThat(r.medianDelayMinutes()).isNaN();
    }
}
