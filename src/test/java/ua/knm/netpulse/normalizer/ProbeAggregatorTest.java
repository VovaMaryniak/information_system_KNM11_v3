package ua.knm.netpulse.normalizer;

import org.junit.jupiter.api.Test;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.repository.SignalPointRow;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ProbeAggregatorTest {

    @Test
    void medianRttAndMeanLossPerEntity() {
        Instant t = Instant.parse("2026-12-01T00:00:00Z");
        Probe p1 = new Probe(1L);
        p1.setRegionKey("UA-30");
        p1.setAsn(15895);
        Probe p2 = new Probe(2L);
        p2.setRegionKey("UA-30");
        p2.setAsn(999);
        Probe p3 = new Probe(3L);
        p3.setRegionKey("UA-30");
        List<RawObservation> obs = List.of(
                new RawObservation("probe:1", "atlas.rtt", t, 10, 240),
                new RawObservation("probe:1", "atlas.rtt", t.plusSeconds(240), 20, 240),
                new RawObservation("probe:2", "atlas.rtt", t, 100, 240),
                new RawObservation("probe:3", "atlas.rtt", t, 30, 240),
                new RawObservation("probe:1", "atlas.loss", t, 0, 240),
                new RawObservation("probe:2", "atlas.loss", t, 100, 240),
                new RawObservation("probe:9", "atlas.loss", t, 50, 240));
        List<SignalPointRow> rows = new ProbeAggregator(Duration.ofMinutes(10), "UA", Set.of(15895))
                .aggregate(obs, Map.of(1L, p1, 2L, p2, 3L, p3));
        SignalPointRow rtt = rows.stream().filter(r -> r.entityKey().equals("UA-30") && r.signal().equals("atlas.rtt")).findFirst().orElseThrow();
        assertThat(rtt.value()).isEqualTo(30); // median(15, 100, 30)
        SignalPointRow loss = rows.stream().filter(r -> r.entityKey().equals("UA") && r.signal().equals("atlas.loss")).findFirst().orElseThrow();
        assertThat(loss.value()).isEqualTo(50);
        assertThat(rows).anyMatch(r -> r.entityKey().equals("AS15895"));
        assertThat(rows).noneMatch(r -> r.entityKey().equals("AS999"));
    }
}
