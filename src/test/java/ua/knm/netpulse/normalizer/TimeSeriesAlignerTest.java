package ua.knm.netpulse.normalizer;

import org.junit.jupiter.api.Test;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.repository.SignalPointRow;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class TimeSeriesAlignerTest {

    final TimeSeriesAligner aligner = new TimeSeriesAligner(Duration.ofMinutes(10), 2);
    final Instant t0 = Instant.parse("2026-12-01T00:00:00Z");

    RawObservation obs(SignalType s, int minutes, double v, int step) {
        return new RawObservation("UA", s.key(), t0.plusSeconds(minutes * 60L), v, step);
    }

    @Test
    void floorsToGrid() {
        assertThat(TimeSeriesAligner.floor(Instant.parse("2026-12-01T10:17:59Z"), Duration.ofMinutes(10)))
                .isEqualTo(Instant.parse("2026-12-01T10:10:00Z"));
    }

    @Test
    void averagesFinerStepIntoSlot() {
        List<SignalPointRow> rows = aligner.align(List.of(obs(SignalType.IODA_BGP, 0, 100, 300),
                obs(SignalType.IODA_BGP, 5, 200, 300), obs(SignalType.IODA_BGP, 10, 50, 300)), SignalType.IODA_BGP, Source.IODA);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).value()).isEqualTo(150);
        assertThat(rows.get(0).ts()).isEqualTo(t0);
        assertThat(rows.get(1).value()).isEqualTo(50);
        assertThat(rows.get(0).filled()).isFalse();
    }

    @Test
    void spreadsCoarserStepAndMarksFilled() {
        List<SignalPointRow> rows = aligner.align(List.of(obs(SignalType.IODA_GTR, 0, 7, 1800)), SignalType.IODA_GTR, Source.IODA);
        assertThat(rows).hasSize(3);
        assertThat(rows).allMatch(r -> r.value() == 7);
        assertThat(rows.get(0).filled()).isFalse();
        assertThat(rows.get(1).filled()).isTrue();
    }

    @Test
    void sumAggregationSplitsCoarseValue() {
        List<SignalPointRow> rows = aligner.align(List.of(obs(SignalType.RIPE_UPDATES, 0, 60, 3600)), SignalType.RIPE_UPDATES, Source.RIPESTAT);
        assertThat(rows).hasSize(6);
        assertThat(rows.stream().mapToDouble(SignalPointRow::value).sum()).isCloseTo(60, within(1e-9));
    }

    @Test
    void lastAggregationTakesLastValue() {
        List<SignalPointRow> rows = aligner.align(List.of(obs(SignalType.RIPE_PREFIXES, 0, 10, 300),
                obs(SignalType.RIPE_PREFIXES, 5, 12, 300)), SignalType.RIPE_PREFIXES, Source.RIPESTAT);
        assertThat(rows.get(0).value()).isEqualTo(12);
    }

    @Test
    void interpolatesShortGapsOnly() {
        List<SignalPointRow> rows = aligner.align(List.of(obs(SignalType.IODA_BGP, 0, 100, 600),
                obs(SignalType.IODA_BGP, 30, 160, 600), obs(SignalType.IODA_BGP, 100, 10, 600)), SignalType.IODA_BGP, Source.IODA);
        // 0, (10, 20 інтерпольовані), 30, далі розрив 6 слотів — не заповнюється
        assertThat(rows).extracting(SignalPointRow::value).containsExactly(100.0, 120.0, 140.0, 160.0, 10.0);
        assertThat(rows.get(1).filled()).isTrue();
    }

    @Test
    void emptyInputGivesEmptyOutput() {
        assertThat(aligner.align(List.of(), SignalType.IODA_BGP, Source.IODA)).isEmpty();
    }

    @Test
    void toArrayPlacesValuesOnGridWithNaNGaps() {
        List<SignalPointRow> rows = List.of(new SignalPointRow("UA", "ioda.bgp", t0.plusSeconds(1200), Source.IODA, 5, false));
        double[] a = aligner.toArray(rows, t0, t0.plusSeconds(3600));
        assertThat(a).hasSize(6);
        assertThat(a[2]).isEqualTo(5);
        assertThat(a[0]).isNaN();
    }
}
