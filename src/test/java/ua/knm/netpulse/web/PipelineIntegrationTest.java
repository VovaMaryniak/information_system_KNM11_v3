package ua.knm.netpulse.web;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.collector.dto.ProbeInfo;
import ua.knm.netpulse.collector.dto.ProbeStatusChange;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.collector.dto.SourceEventDraft;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.experiments.ExperimentRunner;
import ua.knm.netpulse.experiments.SnapshotIO;
import ua.knm.netpulse.experiments.SnapshotService;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.normalizer.IngestService;
import ua.knm.netpulse.normalizer.TimeSeriesAligner;
import ua.knm.netpulse.repository.OutageEventRepository;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.scheduler.PipelineService;
import ua.knm.netpulse.support.TestData;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Повний цикл на синтетичних даних без мережі: нормалізація → збереження → виявлення →
 * злиття → сповіщення → REST API → знімок → експерименти.
 */
@SpringBootTest(properties = "netpulse.backup.dir=target/test-backup")
@AutoConfigureMockMvc
@ActiveProfiles("offline")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PipelineIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired IngestService ingest;
    @Autowired PipelineService pipeline;
    @Autowired EntityRegistry registry;
    @Autowired SignalStore store;
    @Autowired OutageEventRepository outages;
    @Autowired SnapshotService snapshots;

    static final int DAYS = 9;
    Instant end;
    Instant start;
    Instant dropStart;
    Instant dropEnd;

    @BeforeAll
    void loadData() {
        registry.ensureEntities();
        end = TimeSeriesAligner.floor(Instant.now(), Duration.ofMinutes(10)).minus(Duration.ofHours(2));
        start = end.minus(Duration.ofDays(DAYS));
        dropStart = end.minus(Duration.ofHours(10));
        dropEnd = dropStart.plus(Duration.ofHours(2));
        int dropIdx = (int) Duration.between(start, dropStart).toMinutes() / 10;

        CollectedBatch ioda = new CollectedBatch("ioda");
        addSeries(ioda, "UA-30", "ioda.bgp", 2000, dropIdx, 0.7, 1);
        addSeries(ioda, "UA-30", "ioda.active", 900, dropIdx, 0.8, 2);
        addSeries(ioda, "UA", "ioda.bgp", 35000, dropIdx, 0.1, 3);
        addSeries(ioda, "AS15895", "ioda.bgp", 3600, dropIdx, 0.6, 4);
        ioda.events().add(new SourceEventDraft("UA-30", "ioda.bgp", dropStart, dropEnd, 120, "ioda-native"));
        ioda.events().add(new SourceEventDraft("AS15895", "ioda.bgp", dropStart, dropEnd, 80, "ioda-native"));
        ingest.ingest(ioda, Source.IODA, start, end);

        CollectedBatch ripe = new CollectedBatch("ripestat");
        addSeries(ripe, "AS15895", "ripe.prefixes", 45, dropIdx, 0.5, 5);
        ingest.ingest(ripe, Source.RIPESTAT, start, end);

        CollectedBatch atlas = new CollectedBatch("atlas");
        atlas.probes().add(new ProbeInfo(126, 15895, 50.45, 30.52, "Connected", start.minus(Duration.ofDays(30)), end, "Kyiv", false));
        atlas.probes().add(new ProbeInfo(127, 15895, 50.40, 30.60, "Connected", start.minus(Duration.ofDays(30)), end, "Kyiv 2", false));
        atlas.probes().add(new ProbeInfo(200, 6849, 49.84, 24.03, "Connected", start.minus(Duration.ofDays(30)), end, "Lviv", false));
        for (long id : new long[]{126, 127, 200}) {
            atlas.statusChanges().add(new ProbeStatusChange(id, start.minus(Duration.ofDays(30)), true, "SNAPSHOT"));
        }
        for (long id : new long[]{126, 127}) {
            atlas.statusChanges().add(new ProbeStatusChange(id, dropStart, false, "MSM7000"));
            atlas.statusChanges().add(new ProbeStatusChange(id, dropEnd, true, "MSM7000"));
        }
        ingest.ingest(atlas, Source.ATLAS, start, end);

        CollectedBatch ping = new CollectedBatch("atlas-ping");
        for (Instant t = end.minus(Duration.ofDays(1)); t.isBefore(end); t = t.plusSeconds(240)) {
            ping.observations().add(new RawObservation("probe:126", "atlas.rtt", t, 20, 240));
            ping.observations().add(new RawObservation("probe:126", "atlas.loss", t, 0, 240));
        }
        ingest.ingest(ping, Source.ATLAS, end.minus(Duration.ofDays(1)), end);
        pipeline.analyze(start.plus(Duration.ofDays(7)), end);
    }

    private void addSeries(CollectedBatch b, String entity, String signal, double base, int dropIdx, double depth, long seed) {
        double[] v = TestData.daily(DAYS, base, 0.2, 0.01, seed);
        TestData.drop(v, dropIdx, dropIdx + 12, depth);
        for (int i = 0; i < v.length; i++) {
            b.observations().add(new RawObservation(entity, signal, start.plus(Duration.ofMinutes(10L * i)), v[i], 600));
        }
    }

    @Test
    @Order(1)
    void pipelineFindsFusedOutageWithSeveralSources() {
        List<OutageEvent> list = outages.search("robust-z", "majority", start, end, 0);
        assertThat(list).anySatisfy(o -> {
            assertThat(o.getEntityKey()).isEqualTo("AS15895");
            assertThat(o.getSourceCount()).isGreaterThanOrEqualTo(2);
        });
        assertThat(list).anySatisfy(o -> {
            assertThat(o.getEntityKey()).isEqualTo("UA-30");
            assertThat(o.getProbesOffline()).isEqualTo(2);
            assertThat(o.getConfidence()).isGreaterThan(0.5);
        });
    }

    @Test
    @Order(2)
    void reprocessingDoesNotDuplicate() {
        long points = store.count();
        long events = outages.count();
        pipeline.analyze(start.plus(Duration.ofDays(7)), end);
        CollectedBatch again = new CollectedBatch("ioda");
        addSeries(again, "UA-30", "ioda.bgp", 2000, 0, 0, 1);
        ingest.ingest(again, Source.IODA, start, end);
        assertThat(store.count()).isEqualTo(points);
        assertThat(outages.count()).isEqualTo(events);
    }

    @Test
    @Order(3)
    void restEndpoints() throws Exception {
        mvc.perform(get("/api/status")).andExpect(status().isOk()).andExpect(jsonPath("$.signalPoints", greaterThan(0)));
        mvc.perform(get("/api/entities")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1 + 27 + 7)));
        mvc.perform(get("/api/signals/catalog")).andExpect(status().isOk());
        mvc.perform(get("/api/probes").param("region", "UA-30")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/probes").param("asn", "6849").param("status", "Connected")).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/signals").param("entity", "UA-30").param("from", start.plus(Duration.ofDays(8)).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].points", hasSize(greaterThan(10))));
        mvc.perform(get("/api/signals").param("entity", "UA-30").param("signal", "atlas.online")).andExpect(status().isOk());
        mvc.perform(get("/api/map")).andExpect(status().isOk()).andExpect(jsonPath("$.probes", hasSize(3)));
        mvc.perform(get("/api/map").param("at", dropStart.plus(Duration.ofMinutes(30)).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activeOutages", hasSize(greaterThan(0))));
        mvc.perform(get("/api/geo/regions")).andExpect(status().isOk()).andExpect(content().string(containsString("UA-30")));
        String from = start.toString();
        mvc.perform(get("/api/outages").param("from", from).param("region", "UA-30")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThan(0))));
        mvc.perform(get("/api/outages").param("from", from).param("asn", "15895").param("detector", "threshold").param("fusion", "union"))
                .andExpect(status().isOk());
        long id = outages.search("robust-z", "majority", start, end, 0).get(0).getId();
        mvc.perform(get("/api/outages/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.contributions", hasSize(greaterThan(0))))
                .andExpect(jsonPath("$.event.summaryText", containsString("зв’язок упав на")))
                .andExpect(jsonPath("$.event.statusLabel").isNotEmpty())
                .andExpect(jsonPath("$.event.confidenceLabel").isNotEmpty())
                .andExpect(jsonPath("$.event.durationText").isNotEmpty())
                .andExpect(jsonPath("$.event.depth").isNumber())
                .andExpect(jsonPath("$.contributions[0].signalName").isNotEmpty())
                .andExpect(jsonPath("$.series[0].name").isNotEmpty());
        mvc.perform(get("/api/outages").param("from", from).param("entity", "UA-30")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].entity").value("UA-30"))
                .andExpect(jsonPath("$[0].summaryText", containsString("м. Київ")));
        mvc.perform(get("/api/map")).andExpect(jsonPath("$.entities[0].statusLabel").isNotEmpty());
        mvc.perform(get("/api/analytics/providers").param("from", from))
                .andExpect(jsonPath("$[0].statusLabel").isNotEmpty()).andExpect(jsonPath("$[0].availabilityText").isNotEmpty());
        mvc.perform(get("/api/outages/999999")).andExpect(status().isNotFound());
        for (String a : List.of("providers", "regions", "sources", "heatmap", "health")) {
            mvc.perform(get("/api/analytics/" + a).param("from", from)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/alerts")).andExpect(status().isOk());
        mvc.perform(get("/api/alerts").param("active", "true")).andExpect(status().isOk());
        mvc.perform(get("/api/fetch-log")).andExpect(status().isOk());
        mvc.perform(get("/api/export.csv").param("from", from)).andExpect(status().isOk())
                .andExpect(content().string(containsString("entity_key")));
        mvc.perform(get("/api/export.geojson").param("from", from)).andExpect(status().isOk())
                .andExpect(content().string(containsString("FeatureCollection")));
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(view().name("now"))
                .andExpect(content().string(containsString("Що зараз")));
        mvc.perform(get("/map")).andExpect(status().isOk()).andExpect(view().name("map"))
                .andExpect(content().string(containsString("Карта стану зв’язку")));
        mvc.perform(get("/api/map")).andExpect(status().isOk())
                .andExpect(jsonPath("$.entities[0].nameLocative").isNotEmpty());
        mvc.perform(get("/outages")).andExpect(status().isOk()).andExpect(view().name("outages"))
                .andExpect(content().string(containsString("Скинути фільтри")));
        mvc.perform(get("/outages/" + id)).andExpect(status().isOk()).andExpect(view().name("outage"));
        mvc.perform(get("/providers")).andExpect(status().isOk()).andExpect(view().name("ranking"))
                .andExpect(content().string(containsString("Наскільки стабільні провайдери?")));
        mvc.perform(get("/regions")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Як працює зв’язок в областях?")));
        mvc.perform(get("/how-it-works")).andExpect(status().isOk()).andExpect(view().name("how"))
                .andExpect(content().string(containsString("Словник термінів")))
                .andExpect(content().string(containsString("80–100")));
        mvc.perform(get("/research")).andExpect(status().isOk()).andExpect(view().name("research"))
                .andExpect(content().string(containsString("robust-z")));
        mvc.perform(get("/api/research/experiments")).andExpect(status().isOk())
                .andExpect(jsonPath("$.files").isArray());
        mvc.perform(get("/api/research/files/..%2Fpom.xml")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/research/files/missing_file.csv")).andExpect(status().isNotFound());
        mvc.perform(get("/dashboard")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/events/" + id)).andExpect(status().is3xxRedirection());
        mvc.perform(get("/api/overview")).andExpect(status().isOk())
                .andExpect(jsonPath("$.summaryText").isNotEmpty())
                .andExpect(jsonPath("$.country.statusLabel").isNotEmpty())
                .andExpect(jsonPath("$.lastUpdateText").exists())
                .andExpect(jsonPath("$.warnings").isArray())
                .andExpect(jsonPath("$.degraded").isArray());
    }

    @Test
    @Order(4)
    void restValidationErrors() throws Exception {
        mvc.perform(get("/api/outages").param("minConfidence", "2")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/outages").param("detector", "magic")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/outages").param("fusion", "magic")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/outages").param("from", "yesterday")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/signals").param("entity", "XX")).andExpect(status().isNotFound());
        mvc.perform(get("/api/signals")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/signals").param("entity", "UA").param("from", "2026-12-02").param("to", "2026-12-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/collect").param("source", "bogus")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/collect").param("source", "ioda").param("mode", "weird")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/snapshot").param("days", "0")).andExpect(status().isBadRequest());
    }

    @Test
    @Order(4)
    void backupEndpoints() throws Exception {
        // БД у пам'яті (профіль offline): копіювати нічого — 501 із поясненням;
        // створення копій файлової H2 перевіряє BackupServiceTest
        mvc.perform(get("/api/admin/backups")).andExpect(status().isOk())
                .andExpect(jsonPath("$.supported").value(false))
                .andExpect(jsonPath("$.files").isEmpty());
        mvc.perform(post("/api/admin/backup")).andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.detail", containsString("pg_dump")));
        mvc.perform(get("/api/admin/backups/netpulse-2026-12-07-0330.zip")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/backups/netpulse-..zip")).andExpect(status().isNotFound());
        mvc.perform(get("/research")).andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"backup\"")));
    }

    @Test
    @Order(5)
    void snapshotAndExperiments(@TempDir Path tmp) throws Exception {
        Path snap = snapshots.export(tmp.resolve("snapshot-test"), DAYS + 1);
        assertThat(Files.exists(snap.resolve("signals.csv.gz"))).isTrue();
        var s = SnapshotIO.read(snap);
        assertThat(s.series()).containsKey("UA-30|ioda.bgp");
        assertThat(s.nativeEvents()).hasSize(2);
        Path gt = tmp.resolve("incidents.csv");
        Files.writeString(gt, "start_utc,end_utc,entities,description,reference\n# comment\n"
                + dropStart.toString().replace("Z", "") + "," + dropEnd.toString().replace("Z", "") + ",UA-30;AS15895,test incident,\n");
        ExperimentRunner.Config cfg = new ExperimentRunner.Config(List.of("threshold", "robust-z", "cusum", "stl"),
                List.of("union", "majority", "weighted"), tmp.resolve("results"), 42, true, true, gt, Duration.ofMinutes(30), Double.NaN);
        Path out = new ExperimentRunner(cfg).run(s);
        List<String> files = new ArrayList<>();
        try (var st = Files.list(out)) {
            st.forEach(p -> files.add(p.getFileName().toString()));
        }
        assertThat(files).contains("summary.csv", "summary.md", "summary_f1.png", "weights.csv", "source_contribution.csv",
                "atlas_local.csv", "sensitivity.csv", "synthetic_summary.csv", "synthetic_recall_by_depth.png", "ground_truth.csv");
        assertThat(files).anyMatch(f -> f.startsWith("case_1_"));
        assertThat(Files.readString(out.resolve("summary.md"))).contains("Зведена таблиця");
    }
}
