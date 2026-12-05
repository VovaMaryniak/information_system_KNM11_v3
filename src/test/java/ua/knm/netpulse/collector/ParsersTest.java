package ua.knm.netpulse.collector;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import ua.knm.netpulse.collector.dto.ProbeInfo;
import ua.knm.netpulse.collector.dto.ProbeStatusChange;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.collector.dto.SourceEventDraft;
import ua.knm.netpulse.normalizer.RegionDirectory;
import ua.knm.netpulse.support.TestData;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Розбір реальних відповідей API, збережених у фікстурах. */
class ParsersTest {

    @Test
    void iodaRawSignalsCountry() {
        List<RawObservation> obs = IodaCollector.parseSignals(TestData.json("ioda/signals-raw-country-UA.json"), "UA");
        Map<String, Long> bySignal = obs.stream().collect(Collectors.groupingBy(RawObservation::signal, Collectors.counting()));
        assertThat(bySignal).containsKeys("ioda.bgp", "ioda.active", "ioda.telescope", "ioda.gtr");
        assertThat(obs).allMatch(o -> o.entityKey().equals("UA"));
        RawObservation bgp = obs.stream().filter(o -> o.signal().equals("ioda.bgp")).findFirst().orElseThrow();
        assertThat(bgp.stepSeconds()).isEqualTo(300);
        assertThat(bgp.value()).isGreaterThan(30000);
    }

    @Test
    void iodaRawSignalsAsn() {
        List<RawObservation> obs = IodaCollector.parseSignals(TestData.json("ioda/signals-raw-asn-15895.json"), "AS15895");
        assertThat(obs).extracting(RawObservation::signal).contains("ioda.bgp", "ioda.active").doesNotContain("ioda.gtr");
    }

    @Test
    void iodaRegionsMappedToIso() {
        Map<String, String> m = IodaCollector.parseRegionEntities(TestData.json("ioda/entities-regions-UA.json"),
                new RegionDirectory(new ObjectMapper()));
        assertThat(m).hasSize(27).containsEntry("4377", "UA-30").containsEntry("4366", "UA-32").containsEntry("4360", "UA-46");
    }

    @Test
    void iodaEvents() {
        Map<String, String> codes = Map.of("4369", "UA-18", "4378", "UA-65");
        List<SourceEventDraft> ev = IodaCollector.parseEvents(TestData.json("ioda/outages-events-regions-UA.json"), "UA", codes);
        assertThat(ev).isNotEmpty().allMatch(e -> codes.containsValue(e.entityKey()));
        List<SourceEventDraft> country = IodaCollector.parseEvents(TestData.json("ioda/outages-events-country-UA.json"), "UA", Map.of());
        assertThat(country).hasSize(3).allMatch(e -> e.signal().equals("ioda.bgp") && e.detector().equals("ioda-native"));
        assertThat(country.get(0).end()).isEqualTo(country.get(0).start().plusSeconds(3600));
    }

    @Test
    void iodaAlertsBecomeIntervals() {
        List<SourceEventDraft> al = IodaCollector.parseAlerts(TestData.json("ioda/outages-alerts-country-UA.json"), "UA",
                Instant.parse("2026-12-05T00:00:00Z"));
        assertThat(al).isNotEmpty().allMatch(a -> a.detector().equals(IodaCollector.ALERT_DETECTOR) && !a.end().isBefore(a.start()));
        assertThat(al.get(0).score()).isBetween(0.0, 1.0);
    }

    @Test
    void atlasProbes() {
        List<ProbeInfo> p = AtlasCollector.parseProbes(TestData.json("atlas/probes-UA.json"));
        assertThat(p).hasSize(500);
        ProbeInfo first = p.get(0);
        assertThat(first.id()).isEqualTo(126);
        assertThat(first.asn()).isEqualTo(29067);
        assertThat(first.lat()).isEqualTo(50.4205);
        assertThat(first.status()).isEqualTo("Connected");
        List<ProbeStatusChange> snap = AtlasCollector.snapshotChanges(p);
        assertThat(snap).isNotEmpty().allMatch(c -> c.origin().equals("SNAPSHOT"));
    }

    @Test
    void atlasConnectionLog() {
        List<ProbeStatusChange> c = AtlasCollector.parseConnectionLog(TestData.json("atlas/msm7000-connection-events-probe126.json"));
        assertThat(c).isNotEmpty().allMatch(x -> x.probeId() == 126);
        assertThat(c.get(0).connected()).isFalse();
        assertThat(c.get(1).connected()).isTrue();
    }

    @Test
    void atlasPingResults() {
        List<RawObservation> obs = AtlasPingCollector.parsePingResults(TestData.json("atlas/msm1001-kroot-ping-probe126.json"));
        assertThat(obs).extracting(RawObservation::signal).contains("atlas.rtt", "atlas.loss");
        assertThat(obs).allMatch(o -> o.entityKey().equals("probe:126"));
        assertThat(obs.stream().filter(o -> o.signal().equals("atlas.rtt")).findFirst().orElseThrow().value()).isBetween(1.0, 200.0);
    }

    @Test
    void ripeStatRoutingHistory() {
        List<RawObservation> obs = RipeStatCollector.parseRoutingHistory(TestData.json("ripestat/routing-history-AS15895.json"),
                "AS15895", Instant.parse("2026-11-29T00:00:00Z"), Instant.parse("2026-12-05T00:00:00Z"), 10);
        assertThat(obs).isNotEmpty();
        RawObservation prefixes = obs.stream().filter(o -> o.signal().equals("ripe.prefixes")).findFirst().orElseThrow();
        assertThat(prefixes.value()).isBetween(30.0, 60.0);
        assertThat(obs.stream().filter(o -> o.signal().equals("ripe.visibility")).mapToDouble(RawObservation::value).max().orElse(0))
                .isBetween(0.9, 1.0);
    }

    @Test
    void ripeStatOtherCalls() {
        assertThat(RipeStatCollector.parseHolder(TestData.json("ripestat/as-overview-AS15895.json"))).contains("Kyivstar");
        assertThat(RipeStatCollector.parseRoutingStatus(TestData.json("ripestat/routing-status-AS15895.json"), "AS15895"))
                .singleElement().satisfies(o -> assertThat(o.value()).isEqualTo(1.0));
        List<RawObservation> upd = RipeStatCollector.parseUpdates(TestData.json("ripestat/bgp-update-activity-AS15895-fine.json"), "AS15895");
        assertThat(upd).hasSizeGreaterThan(100).allMatch(o -> o.stepSeconds() == 600);
    }
}
