package ua.knm.netpulse.normalizer;

import org.junit.jupiter.api.Test;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.repository.SignalPointRow;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class AtlasAvailabilityBuilderTest {

    final Instant t0 = Instant.parse("2026-12-01T00:00:00Z");
    final AtlasAvailabilityBuilder b = new AtlasAvailabilityBuilder(Duration.ofMinutes(10), Duration.ofDays(7), "UA", List.of(15895));

    Probe probe(long id, String region, int asn) {
        Probe p = new Probe(id);
        p.setRegionKey(region);
        p.setAsn(asn);
        return p;
    }

    ProbeStatusEvent ev(long id, int minute, boolean up) {
        return new ProbeStatusEvent(id, t0.plusSeconds(minute * 60L), up, "MSM7000");
    }

    @Test
    void computesOnlineShareByRegionProviderAndCountry() {
        List<Probe> probes = List.of(probe(1, "UA-30", 15895), probe(2, "UA-30", 6849));
        // зонд 1 відключений з 20 до 40 хв, зонд 2 завжди онлайн
        List<ProbeStatusEvent> evs = List.of(ev(1, -100, true), ev(1, 20, false), ev(1, 40, true), ev(2, -100, true));
        List<SignalPointRow> rows = b.build(probes, evs, t0, t0.plusSeconds(3600));
        Map<String, List<SignalPointRow>> by = rows.stream().collect(Collectors.groupingBy(SignalPointRow::entityKey));
        assertThat(by.keySet()).containsExactlyInAnyOrder("UA", "UA-30", "AS15895");
        assertThat(by.get("UA-30").get(0).value()).isEqualTo(1.0);
        assertThat(by.get("UA-30").get(2).value()).isEqualTo(0.5);
        assertThat(by.get("AS15895").get(3).value()).isEqualTo(0.0);
        assertThat(by.get("AS15895").get(4).value()).isEqualTo(1.0);
    }

    @Test
    void partialSlotGivesFractionalShare() {
        List<ProbeStatusEvent> evs = List.of(ev(1, -100, true), ev(1, 5, false));
        List<SignalPointRow> rows = b.build(List.of(probe(1, "UA-46", 1)), evs, t0, t0.plusSeconds(600));
        assertThat(rows.stream().filter(r -> r.entityKey().equals("UA-46")).findFirst().orElseThrow().value()).isEqualTo(0.5);
    }

    @Test
    void probeDeadForLongIsExcluded() {
        List<ProbeStatusEvent> evs = List.of(ev(1, -60 * 24 * 10, false));
        List<SignalPointRow> rows = b.build(List.of(probe(1, "UA-46", 1)), evs, t0, t0.plusSeconds(1200));
        assertThat(rows).isEmpty();
    }

    @Test
    void stateBeforeFirstDisconnectIsConnected() {
        var segs = b.segments(List.of(ev(1, 30, false)), t0.plusSeconds(7200).getEpochSecond());
        assertThat(b.connectedFraction(segs, t0.getEpochSecond(), t0.plusSeconds(600).getEpochSecond())).isEqualTo(1.0);
        var segs2 = b.segments(List.of(ev(1, 30, true)), t0.plusSeconds(7200).getEpochSecond());
        assertThat(b.connectedFraction(segs2, t0.getEpochSecond(), t0.plusSeconds(600).getEpochSecond())).isNaN();
    }

    @Test
    void findsOfflineProbesInInterval() {
        List<ProbeStatusEvent> evs = List.of(ev(1, -10, true), ev(1, 20, false), ev(1, 30, true), ev(2, -10, true));
        assertThat(b.offlineDuring(evs, t0, t0.plusSeconds(3600))).containsExactly(1L);
    }
}
