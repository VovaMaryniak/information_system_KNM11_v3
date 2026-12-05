package ua.knm.netpulse.fusion;

import org.junit.jupiter.api.Test;
import ua.knm.netpulse.domain.Source;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class FusionTest {

    final Instant t0 = Instant.parse("2026-12-01T10:00:00Z");

    EventView ev(Source s, String entity, String signal, int startMin, int endMin, double depth) {
        return new EventView(null, s, entity, signal, t0.plusSeconds(startMin * 60L), t0.plusSeconds(endMin * 60L), depth, 0);
    }

    @Test
    void iouOfIntervals() {
        assertThat(IntervalMath.iou(t0, t0.plusSeconds(100), t0.plusSeconds(50), t0.plusSeconds(150))).isCloseTo(1.0 / 3, within(1e-9));
        assertThat(IntervalMath.iou(t0, t0.plusSeconds(10), t0.plusSeconds(20), t0.plusSeconds(30))).isZero();
        assertThat(IntervalMath.iou(t0, t0.plusSeconds(10), t0, t0.plusSeconds(10))).isEqualTo(1.0);
    }

    @Test
    void overlapWithTolerance() {
        Duration tol = Duration.ofMinutes(30);
        assertThat(IntervalMath.overlaps(t0, t0.plusSeconds(600), t0.plusSeconds(600 + 1700), t0.plusSeconds(4000), tol)).isTrue();
        assertThat(IntervalMath.overlaps(t0, t0.plusSeconds(600), t0.plusSeconds(600 + 1900), t0.plusSeconds(4000), tol)).isFalse();
    }

    @Test
    void clustersSameEntityWithinTolerance() {
        List<FusedEvent> c = EventClusterer.defaults().cluster(List.of(
                ev(Source.IODA, "UA-30", "ioda.bgp", 0, 60, 0.5),
                ev(Source.ATLAS, "UA-30", "atlas.online", 80, 120, 0.7),   // розрив 20 хв ≤ 30
                ev(Source.RIPESTAT, "UA-30", "ripe.prefixes", 300, 360, 0.2),
                ev(Source.ATLAS, "UA-46", "atlas.online", 0, 60, 0.9)));
        assertThat(c).hasSize(3);
        FusedEvent kyiv = c.stream().filter(x -> x.entityKey().equals("UA-30") && x.members().size() == 2).findFirst().orElseThrow();
        assertThat(kyiv.sources()).containsExactlyInAnyOrder(Source.IODA, Source.ATLAS);
        assertThat(kyiv.start()).isEqualTo(t0);
        assertThat(kyiv.end()).isEqualTo(t0.plusSeconds(7200));
        assertThat(kyiv.depth()).isEqualTo(0.7);
        assertThat(kyiv.firstSource()).isEqualTo(Source.IODA);
        assertThat(kyiv.duration()).isEqualTo(Duration.ofHours(2));
    }

    @Test
    void iouModeRequiresOverlap() {
        EventClusterer iou = new EventClusterer(EventClusterer.Mode.IOU, Duration.ZERO, 0.3);
        assertThat(iou.cluster(List.of(ev(Source.IODA, "UA", "ioda.bgp", 0, 60, 0.5),
                ev(Source.ATLAS, "UA", "atlas.online", 30, 90, 0.5)))).hasSize(1);
        assertThat(iou.cluster(List.of(ev(Source.IODA, "UA", "ioda.bgp", 0, 60, 0.5),
                ev(Source.ATLAS, "UA", "atlas.online", 55, 200, 0.5)))).hasSize(2);
    }

    @Test
    void strategiesSelectDifferently() {
        List<FusedEvent> c = EventClusterer.defaults().cluster(List.of(
                ev(Source.IODA, "UA", "ioda.bgp", 0, 60, 0.5),
                ev(Source.ATLAS, "UA", "atlas.online", 10, 50, 0.5),       // кластер 1: 2 джерела
                ev(Source.ATLAS, "UA-30", "atlas.online", 0, 60, 0.5),     // кластер 2: 1 джерело
                ev(Source.IODA, "UA-46", "ioda.bgp", 0, 60, 0.5),
                ev(Source.IODA, "UA-46", "ioda.active", 0, 60, 0.5)));     // кластер 3: 1 джерело, 2 сигнали
        assertThat(new UnionFusion().select(c)).hasSize(3);
        assertThat(new MajorityVoteFusion(2, 2).select(c)).extracting(FusedEvent::entityKey).containsExactlyInAnyOrder("UA", "UA-46");
        WeightedFusion w = new WeightedFusion(Map.of(Source.IODA, 0.8, Source.ATLAS, 0.5, Source.RIPESTAT, 0.7), 0.75);
        assertThat(w.select(c)).extracting(FusedEvent::entityKey).containsExactlyInAnyOrder("UA", "UA-46");
        assertThat(w.probability(c.get(0))).isCloseTo(0.9, within(1e-9));
        assertThat(w.weights()).containsKey(Source.IODA);
    }

    @Test
    void confidenceGrowsWithEvidence() {
        double one = ConfidenceScorer.score(1, 1, 0.5, 60, 0);
        double two = ConfidenceScorer.score(2, 2, 0.5, 60, 0);
        double three = ConfidenceScorer.score(3, 4, 0.9, 360, 5);
        assertThat(one).isLessThan(two);
        assertThat(two).isLessThan(three);
        assertThat(three).isBetween(0.9, 1.0);
        assertThat(ConfidenceScorer.score(0, 0, 0, 0, 0)).isZero();
    }

    @Test
    void factoryParses() {
        assertThat(FusionFactory.parse(null)).containsExactly("union", "majority", "weighted");
        assertThat(FusionFactory.parse("union")).containsExactly("union");
        assertThatThrownBy(() -> FusionFactory.create("x", Map.of(), 0.5)).isInstanceOf(IllegalArgumentException.class);
        for (String id : FusionFactory.ALL) {
            EventFusionStrategy s = FusionFactory.create(id, Map.of(), 0.5);
            assertThat(s.id()).isEqualTo(id);
            assertThat(s.label()).isNotBlank();
        }
    }
}
