package ua.knm.netpulse.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.normalizer.EntityRegistry;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Автоматичне оновлення за розкладом: IODA та статуси зондів Atlas — кожні 10 хв,
 * результати ping Atlas і RIPEstat — кожні 30 хв. При першому запуску асинхронно
 * завантажується історія (90 днів).
 */
@Component
@ConditionalOnProperty(prefix = "netpulse.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CollectionScheduler {

    private static final Logger log = LoggerFactory.getLogger(CollectionScheduler.class);

    private final PipelineService pipeline;
    private final EntityRegistry registry;
    private final NetPulseProperties props;
    private final AtomicBoolean ready = new AtomicBoolean(false);

    public CollectionScheduler(PipelineService pipeline, EntityRegistry registry, NetPulseProperties props) {
        this.pipeline = pipeline;
        this.registry = registry;
        this.props = props;
    }

    /** Початкове завантаження історії після старту застосунку (у фоні). */
    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        registry.ensureEntities();
        if (props.getScheduler().isBackfill()) {
            log.info("Starting history backfill ({} days)", props.getHistoryDays());
            pipeline.runBackfill(false).forEach(r -> log.info("Backfill {}: {} ({} records)", r.collector(), r.status(), r.records()));
        }
        ready.set(true);
    }

    @Scheduled(cron = "${netpulse.scheduler.ioda-cron:0 */10 * * * *}", zone = "UTC")
    public void ioda() {
        run(List.of("ioda"));
    }

    @Scheduled(cron = "${netpulse.scheduler.atlas-cron:0 2/10 * * * *}", zone = "UTC")
    public void atlas() {
        run(List.of("atlas"));
    }

    @Scheduled(cron = "${netpulse.scheduler.atlas-ping-cron:0 5/30 * * * *}", zone = "UTC")
    public void atlasPing() {
        run(List.of("atlas-ping"));
    }

    @Scheduled(cron = "${netpulse.scheduler.ripestat-cron:0 15/30 * * * *}", zone = "UTC")
    public void ripestat() {
        run(List.of("ripestat"));
    }

    private void run(List<String> names) {
        if (!ready.get()) {
            log.debug("Skipping scheduled run of {}: backfill in progress", names);
            return;
        }
        pipeline.runIncremental(names).forEach(r -> log.info("Scheduled {}: {} ({} records)", r.collector(), r.status(), r.records()));
    }
}
