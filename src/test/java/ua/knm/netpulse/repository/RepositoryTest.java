package ua.knm.netpulse.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import ua.knm.netpulse.domain.Alert;
import ua.knm.netpulse.domain.EventContribution;
import ua.knm.netpulse.domain.FetchLog;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.domain.SourceEvent;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("offline")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(SignalStore.class)
class RepositoryTest {

    @Autowired SignalStore store;
    @Autowired SourceEventRepository sourceEvents;
    @Autowired OutageEventRepository outages;
    @Autowired FetchLogRepository fetchLog;
    @Autowired AlertRepository alerts;
    @Autowired ProbeStatusEventRepository statusEvents;

    final Instant t0 = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void signalUpsertIsIdempotent() {
        List<SignalPointRow> rows = List.of(
                new SignalPointRow("UA", "ioda.bgp", t0, Source.IODA, 1, false),
                new SignalPointRow("UA", "ioda.bgp", t0.plusSeconds(600), Source.IODA, 2, false));
        store.upsert(rows);
        store.upsert(List.of(new SignalPointRow("UA", "ioda.bgp", t0, Source.IODA, 5, true)));
        assertThat(store.count()).isEqualTo(2);
        List<SignalPointRow> loaded = store.load("UA", "ioda.bgp", t0, t0.plusSeconds(3600));
        assertThat(loaded).extracting(SignalPointRow::value).containsExactly(5.0, 2.0);
        assertThat(loaded.get(0).filled()).isTrue();
        assertThat(store.latestTs()).isEqualTo(t0.plusSeconds(600));
        assertThat(store.latestTs("ioda.bgp")).isEqualTo(t0.plusSeconds(600));
        assertThat(store.loadAll(t0, t0.plusSeconds(3600))).containsKey("UA|ioda.bgp");
        assertThat(store.loadSlot(t0)).hasSize(1);
        assertThat(store.loadSlots(List.of(t0, t0.plusSeconds(600)))).hasSize(2);
        assertThat(store.loadSlots(List.of())).isEmpty();
        assertThat(store.listSeries(t0, t0.plusSeconds(3600))).hasSize(1);
        assertThat(store.upsert(List.of())).isZero();
    }

    @Test
    void sourceEventQueriesAndDeletion() {
        sourceEvents.save(new SourceEvent(Source.IODA, "UA", "ioda.bgp", "threshold", t0, t0.plusSeconds(3600), 0.5));
        sourceEvents.save(new SourceEvent(Source.ATLAS, "UA", "atlas.online", "threshold", t0.plusSeconds(7200), t0.plusSeconds(9000), 0.3));
        assertThat(sourceEvents.findOverlapping("threshold", t0, t0.plusSeconds(10000))).hasSize(2);
        assertThat(sourceEvents.findOverlappingAny(List.of("threshold", "cusum"), t0.plusSeconds(8000), t0.plusSeconds(10000))).hasSize(1);
        assertThat(sourceEvents.findBySourceAndEntityKeyAndSignalAndDetectorAndStart(Source.IODA, "UA", "ioda.bgp", "threshold", t0)).isPresent();
        assertThat(sourceEvents.deleteByDetectorEndingFrom("threshold", t0.plusSeconds(5000))).isEqualTo(1);
        assertThat(sourceEvents.countByDetector("threshold")).isEqualTo(1);
    }

    @Test
    void outageWithContributions() {
        OutageEvent o = new OutageEvent("majority|robust-z|UA|1", "UA", "robust-z", "majority", t0, t0.plusSeconds(3600));
        o.setConfidence(0.7);
        o.setDepth(0.5);
        o.addContribution(new EventContribution(null, Source.IODA, "ioda.bgp", "UA", t0, t0.plusSeconds(3600), 0.5, 0));
        o.addContribution(new EventContribution(null, Source.ATLAS, "atlas.online", "UA", t0.plusSeconds(600), t0.plusSeconds(3600), 0.4, 10));
        outages.saveAndFlush(o);
        assertThat(outages.findWithContributionsById(o.getId())).get().satisfies(x -> assertThat(x.getContributions()).hasSize(2));
        assertThat(outages.search("robust-z", "majority", t0, t0.plusSeconds(100), 0.6)).hasSize(1);
        assertThat(outages.search("robust-z", "majority", t0, t0.plusSeconds(100), 0.8)).isEmpty();
        assertThat(outages.searchWithContributions("robust-z", "majority", t0, t0.plusSeconds(100))).hasSize(1);
        assertThat(outages.findStartingFrom("robust-z", "majority", t0)).hasSize(1);
        assertThat(outages.findByEventKey("majority|robust-z|UA|1")).isPresent();
        assertThat(o.durationMinutes()).isEqualTo(60);
    }

    @Test
    void fetchLogAndAlerts() {
        FetchLog f = new FetchLog("ioda", "incremental", t0, t0.plusSeconds(60), Instant.now());
        f.finish(FetchLog.Status.OK, 3, 100, "x".repeat(3000));
        fetchLog.save(f);
        assertThat(f.getMessage()).hasSizeLessThan(2000);
        assertThat(fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc("ioda", "OK")).isPresent();
        assertThat(fetchLog.existsByCollectorAndModeAndStatus("ioda", "incremental", "OK")).isTrue();
        assertThat(fetchLog.findAllByOrderByStartedAtDesc(PageRequest.of(0, 10))).hasSize(1);
        fetchLog.saveAndFlush(new FetchLog("atlas", "backfill", t0, t0.plusSeconds(60), Instant.now()));
        assertThat(fetchLog.failInterrupted(Instant.now())).isEqualTo(1);
        assertThat(fetchLog.findFirstByCollectorOrderByStartedAtDesc("atlas")).get()
                .satisfies(x -> assertThat(x.getStatus()).isEqualTo("FAILED"));
        Alert a = alerts.save(new Alert("k1", "UA-30", Instant.now(), t0, t0.plusSeconds(60), 0.5, 0.7, "warning", "msg"));
        a.update(t0.plusSeconds(120), 0.6, 0.65);
        assertThat(a.getDepth()).isEqualTo(0.6);
        assertThat(a.getConfidence()).isEqualTo(0.7);
        assertThat(alerts.findByEventKey("k1")).isPresent();
        assertThat(alerts.findTop100ByOrderByEventStartDesc()).hasSize(1);
    }

    @Test
    void probeStatusEvents() {
        statusEvents.save(new ProbeStatusEvent(1L, t0, true, "MSM7000"));
        assertThat(statusEvents.existsByProbeIdAndTsAndOrigin(1L, t0, "MSM7000")).isTrue();
        assertThat(statusEvents.findByProbeIdOrderByTs(1L)).hasSize(1);
        assertThat(statusEvents.findByTsBetweenOrderByTs(t0.minusSeconds(1), t0.plusSeconds(1))).hasSize(1);
    }
}
