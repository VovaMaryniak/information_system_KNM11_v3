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
        // Регулярне оновлення дозволено одразу: колектори, для яких ще вантажиться історія,
        // конвеєр пропускає сам, а решта оновлюються як зазвичай.
        List<String> todo = props.getScheduler().isBackfill() ? pipeline.planBackfill(false) : List.of();
        ready.set(true);
        if (!todo.isEmpty()) {
            log.info("Starting history backfill ({} days) for {}", props.getHistoryDays(), todo);
            pipeline.runBackfill(todo).forEach(r -> log.info("Backfill {}: {} ({} records)", r.collector(), r.status(), r.records()));
        }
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
            log.debug("Skipping scheduled run of {}: application is starting", names);
            return;
        }
        pipeline.runIncremental(names).forEach(r -> log.info("Scheduled {}: {} ({} records)", r.collector(), r.status(), r.records()));
    }
}
