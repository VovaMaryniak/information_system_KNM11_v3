package ua.knm.netpulse.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ua.knm.netpulse.analytics.AlertService;
import ua.knm.netpulse.analytics.HealthIndexService;
import ua.knm.netpulse.domain.Alert;
import ua.knm.netpulse.experiments.SnapshotService;
import ua.knm.netpulse.scheduler.PipelineService;
import ua.knm.netpulse.web.dto.Dtos;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ручний запуск збору і сповіщення.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Operations", description = "Ручний запуск збору, сповіщення")
public class OpsController {

    private static final Logger log = LoggerFactory.getLogger(OpsController.class);

    private final PipelineService pipeline;
    private final AlertService alerts;
    private final HealthIndexService health;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "manual-collect");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean running = new AtomicBoolean(false);

    private final SnapshotService snapshots;

    public OpsController(PipelineService pipeline, AlertService alerts, HealthIndexService health, SnapshotService snapshots) {
        this.snapshots = snapshots;
        this.pipeline = pipeline;
        this.alerts = alerts;
        this.health = health;
    }

    @PostMapping("/collect")
    @Operation(summary = "Ручний запуск збору: source=all|ioda|atlas|ripe, mode=incremental|backfill. "
            + "Виконується у фоні; результат — у /api/fetch-log")
    public ResponseEntity<Dtos.CollectResponse> collect(@RequestParam(defaultValue = "all") String source,
                                                        @RequestParam(defaultValue = "incremental") String mode) {
        List<String> names = pipeline.resolve(source);
        if (!"incremental".equals(mode) && !"backfill".equals(mode)) {
            throw new IllegalArgumentException("mode must be incremental or backfill");
        }
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("A manual collection is already running");
        }
        executor.submit(() -> {
            try {
                var results = "backfill".equals(mode) ? pipeline.runBackfill(true) : pipeline.runIncremental(names);
                results.forEach(r -> log.info("Manual {} {}: {} ({} records)", mode, r.collector(), r.status(), r.records()));
                health.invalidate();
            } catch (RuntimeException e) {
                log.error("Manual collection failed", e);
            } finally {
                running.set(false);
            }
        });
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new Dtos.CollectResponse("accepted", names, mode, "Running in background, see /api/fetch-log"));
    }

    @PostMapping("/snapshot")
    @Operation(summary = "Експорт знімка даних для експериментів у data/snapshot-YYYY-MM-DD")
    public java.util.Map<String, String> snapshot(@RequestParam(defaultValue = "90") int days) {
        if (days < 1 || days > 365) {
            throw new IllegalArgumentException("days must be in [1, 365]");
        }
        return java.util.Map.of("snapshot", snapshots.export(SnapshotService.defaultDir(), days).toAbsolutePath().toString());
    }

    @GetMapping("/alerts")
    @Operation(summary = "Сповіщення (active=true — лише актуальні за останні 6 год)")
    public List<Alert> alerts(@RequestParam(defaultValue = "false") boolean active) {
        return active ? alerts.active(Duration.ofHours(6)) : alerts.recent();
    }
}
