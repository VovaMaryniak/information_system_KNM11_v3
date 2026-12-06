package ua.knm.netpulse.analytics;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.FetchLog;
import ua.knm.netpulse.repository.FetchLogRepository;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.ui.HumanFormatter;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import ua.knm.netpulse.scheduler.PipelineService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Попередження про недоступні джерела на сторінці «Що зараз». */
class OverviewServiceTest {

    private FetchLogRepository fetchLog;
    private SignalStore store;
    private OverviewService service;
    private PipelineService pipeline;

    @BeforeEach
    void setUp() {
        ResourceBundleMessageSource ms = new ResourceBundleMessageSource();
        ms.setBasename("messages");
        ms.setDefaultEncoding("UTF-8");
        ms.setFallbackToSystemLocale(false);
        HumanFormatter human = new HumanFormatter(ms, new NetPulseProperties());
        fetchLog = mock(FetchLogRepository.class);
        store = mock(SignalStore.class);
        when(fetchLog.findFirstByCollectorOrderByStartedAtDesc(anyString())).thenReturn(Optional.empty());
        when(fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc(anyString(), anyString())).thenReturn(Optional.empty());
        pipeline = mock(PipelineService.class);
        when(pipeline.backfilling()).thenReturn(Set.of());
        service = new OverviewService(null, null, null, null, null, fetchLog, store, new NetPulseProperties(), human, pipeline);
    }

    private static FetchLog log(String collector, FetchLog.Status status) {
        FetchLog l = new FetchLog(collector, "incremental", Instant.now(), Instant.now(), Instant.now());
        if (status != FetchLog.Status.RUNNING) {
            l.finish(status, 1, 1, null);
        }
        return l;
    }

    @Test
    void noWarningsWhenCollectorsAreFreshRunningOrNeverRan() {
        FetchLog ok = log("ioda", FetchLog.Status.OK);
        when(fetchLog.findFirstByCollectorOrderByStartedAtDesc("ioda")).thenReturn(Optional.of(ok));
        when(fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc("ioda", "OK")).thenReturn(Optional.of(ok));
        when(fetchLog.findFirstByCollectorOrderByStartedAtDesc("atlas"))
                .thenReturn(Optional.of(log("atlas", FetchLog.Status.RUNNING)));
        assertThat(service.warnings(Instant.now())).isEmpty();
    }

    @Test
    void failedCollectorProducesHumanWarningWithKyivTime() {
        when(fetchLog.findFirstByCollectorOrderByStartedAtDesc("ioda"))
                .thenReturn(Optional.of(log("ioda", FetchLog.Status.FAILED)));
        when(store.latestTs("ioda.bgp")).thenReturn(Instant.parse("2026-12-06T12:20:00Z"));
        List<OverviewService.SourceWarning> w = service.warnings(Instant.now());
        assertThat(w).hasSize(1);
        assertThat(w.get(0).source()).isEqualTo("IODA");
        assertThat(w.get(0).text()).startsWith("Дані IODA тимчасово недоступні").contains("14:20");
    }

    @Test
    void staleSuccessIsAlsoAWarningAndOneWarningPerSource() {
        FetchLog ok = log("atlas", FetchLog.Status.OK);
        when(fetchLog.findFirstByCollectorOrderByStartedAtDesc("atlas")).thenReturn(Optional.of(ok));
        when(fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc("atlas", "OK")).thenReturn(Optional.of(ok));
        when(fetchLog.findFirstByCollectorOrderByStartedAtDesc("atlas-ping"))
                .thenReturn(Optional.of(log("atlas-ping", FetchLog.Status.FAILED)));
        List<OverviewService.SourceWarning> w = service.warnings(Instant.now().plus(Duration.ofHours(3)));
        assertThat(w).hasSize(1);
        assertThat(w.get(0).source()).isEqualTo("ATLAS");
        assertThat(w.get(0).text()).endsWith("тимчасово недоступні.").doesNotContain("{0}");
    }

    @Test
    void sourceStillLoadingHistoryIsNotReportedAsUnavailable() {
        when(pipeline.backfilling()).thenReturn(Set.of("ripestat"));
        when(fetchLog.findFirstByCollectorOrderByStartedAtDesc("ripestat"))
                .thenReturn(Optional.of(log("ripestat", FetchLog.Status.FAILED)));
        assertThat(service.warnings(Instant.now())).isEmpty();
        assertThat(service.loadingText()).contains("90 днів").contains("RIPEstat");
        when(pipeline.backfilling()).thenReturn(Set.of());
        assertThat(service.loadingText()).isNull();
    }
}
