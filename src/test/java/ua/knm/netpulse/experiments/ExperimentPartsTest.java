package ua.knm.netpulse.experiments;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ua.knm.netpulse.detection.SeriesView;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.support.TestData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExperimentPartsTest {

    final Instant t0 = Instant.parse("2026-11-01T00:00:00Z");

    @Test
    void groundTruthMergesAndFiltersIodaEvents() {
        List<Interval> native_ = List.of(
                new Interval("UA-30", t0, t0.plusSeconds(3600), "ioda-native", "ioda.bgp"),
                new Interval("UA-30", t0.plusSeconds(1800), t0.plusSeconds(5400), "ioda-native", "ioda.active"),
                new Interval("UA-30", t0, t0.plus(Duration.ofDays(14)), "ioda-native", "ioda.bgp"),   // занадто довга
                new Interval("UA-46", t0, t0.plusSeconds(300), "ioda-native", "ioda.bgp"),            // занадто коротка
                new Interval("UA", t0, t0.plusSeconds(3600), "ioda-alert", "ioda.bgp"));
        Snapshot s = new Snapshot("x", t0, t0.plus(Duration.ofDays(10)), Duration.ofMinutes(10), Map.of(), native_, Map.of(), List.of());
        List<Interval> gt = GroundTruth.fromIoda(s);
        assertThat(gt).singleElement().satisfies(g -> {
            assertThat(g.entity()).isEqualTo("UA-30");
            assertThat(g.end()).isEqualTo(t0.plusSeconds(5400));
            assertThat(g.note()).isEqualTo("ioda.bgp+ioda.active");
        });
    }

    @Test
    void manualGroundTruth(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("i.csv");
        Files.writeString(f, "start_utc,end_utc,entities,description,reference\n2023-12-12T04:00,2023-12-13T00:00,AS15895;UA,Kyivstar,https://x\n");
        assertThat(GroundTruth.manual(f)).hasSize(2).allMatch(i -> i.origin().equals("manual"));
        assertThat(GroundTruth.manual(tmp.resolve("missing.csv"))).isEmpty();
        Path g = tmp.resolve("g.csv");
        Files.writeString(g, "# коментар\n# ще коментар\nstart_utc,end_utc,entities,description,reference\n\n"
                + "2026-10-01T04:00:00Z,2026-10-01 06:00,UA-30,x,\n");
        assertThat(GroundTruth.manual(g)).singleElement()
                .satisfies(i -> assertThat(i.end()).isEqualTo(Instant.parse("2026-10-01T06:00:00Z")));
        assertThat(GroundTruth.manual(tmp.resolve("missing.csv"))).isEmpty();
        Files.writeString(g, "start_utc,end_utc,entities\nyesterday,today,UA\n");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> GroundTruth.manual(g)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("yesterday");
    }

    @Test
    void syntheticInjectionIsDeterministic() {
        Map<String, SeriesView> series = new LinkedHashMap<>();
        double[] v = TestData.daily(10, 100, 0.2, 0.01, 1);
        series.put("UA|ioda.bgp", new SeriesView("UA", SignalType.IODA_BGP, t0, Duration.ofMinutes(10), v));
        series.put("UA|atlas.loss", new SeriesView("UA", SignalType.ATLAS_LOSS, t0, Duration.ofMinutes(10), new double[v.length]));
        SyntheticInjector.Result a = new SyntheticInjector(42, 3).inject(series, t0.plus(Duration.ofDays(7)), List.of());
        SyntheticInjector.Result b = new SyntheticInjector(42, 3).inject(series, t0.plus(Duration.ofDays(7)), List.of());
        assertThat(a.injected()).hasSize(3).isEqualTo(b.injected());
        assertThat(series.get("UA|ioda.bgp").raw()).isEqualTo(v); // оригінал не змінюється
        Interval first = a.injected().get(0);
        int idx = series.get("UA|ioda.bgp").indexOf(first.start());
        assertThat(a.series().get("UA|ioda.bgp").raw()[idx]).isLessThan(v[idx]);
        assertThat(a.series().get("UA|atlas.loss").raw()[idx]).isGreaterThan(0);
        assertThat(a.params().get(first)[0]).isBetween(0.1, 0.9);
    }

    @Test
    void injectionTransformsRespectSignalOrientation() {
        assertThat(SyntheticInjector.apply(SignalType.IODA_BGP, 100, 0.5)).isEqualTo(50);
        assertThat(SyntheticInjector.apply(SignalType.ATLAS_RTT, 20, 0.5)).isEqualTo(40);
        assertThat(SyntheticInjector.apply(SignalType.ATLAS_LOSS, 0, 0.3)).isCloseTo(30, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(SyntheticInjector.apply(SignalType.IODA_BGP, Double.NaN, 0.5)).isNaN();
    }

    @Test
    void cliParsesArgumentsAndRejectsMissingSnapshot() {
        assertThat(ExperimentCli.parse(new String[]{"--detectors=all", "--synthetic"})).containsEntry("detectors", "all")
                .containsEntry("synthetic", "true");
        assertThat(ExperimentCli.run(new String[]{"--snapshot=/no/such/dir"})).isEqualTo(2);
    }
}
