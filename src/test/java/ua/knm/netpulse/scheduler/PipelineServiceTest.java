package ua.knm.netpulse.scheduler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.knm.netpulse.analytics.AlertService;
import ua.knm.netpulse.analytics.HealthIndexService;
import ua.knm.netpulse.collector.SignalCollector;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.detection.DetectionService;
import ua.knm.netpulse.domain.FetchLog;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.fusion.FusionService;
import ua.knm.netpulse.normalizer.IngestService;
import ua.knm.netpulse.repository.FetchLogRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Регулярне оновлення: повтор невдалого завантаження історії, пропуск колекторів, що вантажать історію. */
class PipelineServiceTest {

    private SignalCollector ioda;
    private FetchLogRepository fetchLog;
    private HealthIndexService health;
    private PipelineService pipeline;

    @BeforeEach
    void setUp() {
        ioda = mock(SignalCollector.class);
        when(ioda.name()).thenReturn("ioda");
        when(ioda.source()).thenReturn(Source.IODA);
        when(ioda.maxHistoryDays(any(Integer.class))).thenAnswer(i -> i.getArgument(0));
        when(ioda.collect(any(), any(), anyBoolean())).thenReturn(new CollectedBatch("ioda"));
        fetchLog = mock(FetchLogRepository.class);
        when(fetchLog.save(any())).thenAnswer(i -> i.getArgument(0));
        when(fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc(anyString(), anyString())).thenReturn(Optional.empty());
        when(fetchLog.findFirstByCollectorAndModeOrderByStartedAtDesc(anyString(), anyString())).thenReturn(Optional.empty());
        health = mock(HealthIndexService.class);
        pipeline = new PipelineService(List.of(ioda), mock(IngestService.class), mock(DetectionService.class),
                mock(FusionService.class), mock(AlertService.class), fetchLog, new NetPulseProperties(), health);
    }

    @Test
    void missingHistoryIsRetriedByRegularRun() {
        when(fetchLog.existsByCollectorAndModeAndStatus("ioda", "backfill", "OK")).thenReturn(false);
        var r = pipeline.runIncremental(List.of("ioda"));
        assertThat(r).hasSize(1);
        verify(ioda).collect(any(), any(), eq(true));
        verify(health, org.mockito.Mockito.atLeastOnce()).invalidate();
        assertThat(pipeline.backfilling()).isEmpty();
    }

    @Test
    void recentFailedBackfillIsNotRetriedYet() {
        when(fetchLog.existsByCollectorAndModeAndStatus("ioda", "backfill", "OK")).thenReturn(false);
        FetchLog failed = new FetchLog("ioda", "backfill", Instant.now(), Instant.now(), Instant.now().minus(Duration.ofMinutes(10)));
        when(fetchLog.findFirstByCollectorAndModeOrderByStartedAtDesc("ioda", "backfill")).thenReturn(Optional.of(failed));
        pipeline.runIncremental(List.of("ioda"));
        verify(ioda).collect(any(), any(), eq(false));
        verify(ioda, never()).collect(any(), any(), eq(true));
    }

    @Test
    void collectorWithHistoryRunsIncrementally() {
        when(fetchLog.existsByCollectorAndModeAndStatus("ioda", "backfill", "OK")).thenReturn(true);
        pipeline.runIncremental(List.of("ioda"));
        verify(ioda).collect(any(), any(), eq(false));
    }

    @Test
    void collectorBeingBackfilledIsSkipped() {
        when(fetchLog.existsByCollectorAndModeAndStatus("ioda", "backfill", "OK")).thenReturn(false);
        assertThat(pipeline.planBackfill(false)).containsExactly("ioda");
        assertThat(pipeline.backfilling()).containsExactly("ioda");
        assertThat(pipeline.runIncremental(List.of("ioda"))).isEmpty();
        verify(ioda, never()).collect(any(), any(), anyBoolean());
        pipeline.runBackfill(List.of("ioda"));
        verify(ioda).collect(any(), any(), eq(true));
        assertThat(pipeline.backfilling()).isEmpty();
    }

    @Test
    void slowSourceIsBackfilledAfterAnalysisOfFastOnes() {
        SignalCollector ripe = mock(SignalCollector.class);
        when(ripe.name()).thenReturn("ripestat");
        when(ripe.source()).thenReturn(Source.RIPESTAT);
        when(ripe.maxHistoryDays(any(Integer.class))).thenAnswer(i -> i.getArgument(0));
        when(ripe.collect(any(), any(), anyBoolean())).thenReturn(new CollectedBatch("ripestat"));
        DetectionService detection = mock(DetectionService.class);
        PipelineService p = new PipelineService(List.of(ripe, ioda), mock(IngestService.class), detection,
                mock(FusionService.class), mock(AlertService.class), fetchLog, new NetPulseProperties(), health);
        when(fetchLog.existsByCollectorAndModeAndStatus(anyString(), eq("backfill"), eq("OK"))).thenReturn(false);
        p.runBackfill(p.planBackfill(false));
        var order = org.mockito.Mockito.inOrder(ioda, detection, ripe);
        order.verify(ioda).collect(any(), any(), eq(true));
        order.verify(detection).detect(any(), any(), any());
        order.verify(ripe).collect(any(), any(), eq(true));
        order.verify(detection).detect(any(), any(), any());
        assertThat(p.backfilling()).isEmpty();
    }
}
