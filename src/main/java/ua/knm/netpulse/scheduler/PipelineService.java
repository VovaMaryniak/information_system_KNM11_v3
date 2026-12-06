package ua.knm.netpulse.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ua.knm.netpulse.analytics.AlertService;
import ua.knm.netpulse.analytics.HealthIndexService;
import ua.knm.netpulse.collector.SignalCollector;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.detection.DetectionService;
import ua.knm.netpulse.detection.DetectorFactory;
import ua.knm.netpulse.domain.FetchLog;
import ua.knm.netpulse.fusion.FusionFactory;
import ua.knm.netpulse.fusion.FusionService;
import ua.knm.netpulse.normalizer.IngestService;
import ua.knm.netpulse.normalizer.TimeSeriesAligner;
import ua.knm.netpulse.repository.FetchLogRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Конвеєр «збір → нормалізація → виявлення → злиття → сповіщення». Кожне джерело
 * обробляється незалежно: збій одного колектора фіксується в {@code fetch_log}
 * і не зупиняє решту.
 */
@Service
public class PipelineService {

    private static final Logger log = LoggerFactory.getLogger(PipelineService.class);

    /** Результат запуску одного колектора. */
    public record RunResult(String collector, String status, int records, int requests, String message) {
    }

    private final Map<String, SignalCollector> collectors = new LinkedHashMap<>();
    private final IngestService ingest;
    private final DetectionService detection;
    private final FusionService fusion;
    private final AlertService alerts;
    private final FetchLogRepository fetchLog;
    private final NetPulseProperties props;
    private final HealthIndexService health;
    /** Запис даних у базу (короткі операції). */
    private final ReentrantLock ingestLock = new ReentrantLock();
    /**
     * Виявлення й злиття подій. Окреме блокування: довгий аналіз історії не затримує
     * запис свіжих даних, тож карта й індекс стану оновлюються під час нього.
     */
    private final ReentrantLock analysisLock = new ReentrantLock();

    public PipelineService(List<SignalCollector> collectors, IngestService ingest, DetectionService detection,
                           FusionService fusion, AlertService alerts, FetchLogRepository fetchLog, NetPulseProperties props,
                           HealthIndexService health) {
        // порядок важливий: статуси зондів Atlas потрібні колектору ping
        List<String> order = List.of("ioda", "atlas", "atlas-ping", "ripestat");
        collectors.stream()
                .sorted(java.util.Comparator.comparingInt((SignalCollector c) -> order.contains(c.name()) ? order.indexOf(c.name()) : 99)
                        .thenComparing(SignalCollector::name))
                .forEach(c -> this.collectors.put(c.name(), c));
        this.ingest = ingest;
        this.detection = detection;
        this.fusion = fusion;
        this.alerts = alerts;
        this.fetchLog = fetchLog;
        this.props = props;
        this.health = health;
    }

    /** @return назви зареєстрованих колекторів */
    public List<String> collectorNames() {
        return List.copyOf(collectors.keySet());
    }

    /**
     * Розгортає назву джерела з API у перелік колекторів.
     *
     * @param source all | ioda | atlas | ripe | назва колектора
     * @return колектори
     */
    public List<String> resolve(String source) {
        String s = source == null ? "all" : source.trim().toLowerCase();
        return switch (s) {
            case "all" -> collectorNames();
            case "ripe", "ripestat" -> List.of("ripestat");
            case "atlas" -> collectorNames().stream().filter(n -> n.startsWith("atlas")).toList();
            default -> {
                if (!collectors.containsKey(s)) {
                    throw new IllegalArgumentException("Unknown source '" + source + "'. Use all|ioda|atlas|ripe");
                }
                yield List.of(s);
            }
        };
    }

    /** Повторювати невдале завантаження історії не частіше ніж раз на цей проміжок. */
    static final Duration BACKFILL_RETRY = Duration.ofHours(1);

    /** Повільні джерела: їхня історія завантажується після аналізу решти. */
    static final Set<String> SLOW = Set.of("ripestat");

    /** Колектори, для яких зараз триває (або чекає в черзі) завантаження історії. */
    private final Set<String> backfilling = ConcurrentHashMap.newKeySet();

    /** @return колектори, для яких зараз завантажується історія */
    public Set<String> backfilling() {
        return Set.copyOf(backfilling);
    }

    /**
     * Інкрементальний збір останніх даних (з перекриттям) і подальший аналіз.
     * Колектор, для якого ще не завантажено історію, замість цього пробує завантажити її
     * (не частіше ніж раз на годину), тож невдале перше завантаження не потребує перезапуску.
     * Колектори, для яких історія саме завантажується, пропускаються.
     *
     * @param names колектори
     * @return результати
     */
    public List<RunResult> runIncremental(List<String> names) {
        Instant now = Instant.now();
        List<RunResult> out = new ArrayList<>();
        Instant analyzeFrom = now.minus(Duration.ofDays(props.getDetection().getRecomputeDays()));
        for (String n : names) {
            if (backfilling.contains(n)) {
                log.debug("Skipping {}: history backfill in progress", n);
                continue;
            }
            if (props.getScheduler().isBackfill() && needsBackfillRetry(n, now)) {
                log.info("History for {} is missing, retrying backfill", n);
                Instant from = backfillFrom(n, now);
                backfilling.add(n);
                try {
                    out.add(collectOne(n, from, now, "backfill"));
                } finally {
                    backfilling.remove(n);
                }
                if (from.isBefore(analyzeFrom)) {
                    analyzeFrom = from;
                }
                continue;
            }
            Instant from = fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc(n, FetchLog.Status.OK.name())
                    .map(FetchLog::getWindowTo).orElse(now.minus(Duration.ofDays(1)))
                    .minus(props.getScheduler().getOverlap());
            Instant earliest = now.minus(Duration.ofDays(props.getHistoryDays()));
            out.add(collectOne(n, from.isBefore(earliest) ? earliest : from, now, "incremental"));
        }
        if (!out.isEmpty()) {
            lockedAnalyze(analyzeFrom, now);
        }
        return out;
    }

    /** Історії немає, а остання спроба її завантажити була давно (або її не було). */
    private boolean needsBackfillRetry(String name, Instant now) {
        if (fetchLog.existsByCollectorAndModeAndStatus(name, "backfill", FetchLog.Status.OK.name())) {
            return false;
        }
        return fetchLog.findFirstByCollectorAndModeOrderByStartedAtDesc(name, "backfill")
                .map(l -> l.getStartedAt().isBefore(now.minus(BACKFILL_RETRY)))
                .orElse(true);
    }

    private Instant backfillFrom(String name, Instant now) {
        int days = collectors.get(name).maxHistoryDays(props.getHistoryDays());
        return TimeSeriesAligner.floor(now.minus(Duration.ofDays(days)), Duration.ofHours(1));
    }

    /**
     * Завантаження історії (за замовчуванням 90 днів) для всіх колекторів, яким вона ще не завантажена.
     * Колектори обробляються по черзі; після кожного запускається аналіз, і колектор одразу
     * повертається до регулярного оновлення, не чекаючи повільніших джерел (RIPEstat).
     *
     * @param force перезавантажити навіть якщо вже виконано
     * @return результати
     */
    public List<RunResult> runBackfill(boolean force) {
        return runBackfill(planBackfill(force));
    }

    /**
     * Визначає колектори без історії й одразу позначає їх як такі, що чекають на завантаження,
     * щоб регулярне оновлення не запустило для них паралельне завантаження.
     *
     * @param force усі колектори, навіть з уже завантаженою історією
     * @return колектори для {@link #runBackfill(List)}
     */
    public List<String> planBackfill(boolean force) {
        List<String> todo = collectors.keySet().stream()
                .filter(n -> force || !fetchLog.existsByCollectorAndModeAndStatus(n, "backfill", FetchLog.Status.OK.name()))
                .toList();
        backfilling.addAll(todo);
        return todo;
    }

    /**
     * @param todo колектори з {@link #planBackfill(boolean)}
     * @return результати
     */
    public List<RunResult> runBackfill(List<String> todo) {
        List<RunResult> out = new ArrayList<>();
        // Спершу швидкі джерела одне за одним, потім один спільний аналіз, і лише тоді
        // повільний RIPEstat (його API може відповідати годину й довше).
        List<String> fast = todo.stream().filter(n -> !SLOW.contains(n)).toList();
        List<String> slow = todo.stream().filter(SLOW::contains).toList();
        try {
            for (List<String> group : List.of(fast, slow)) {
                if (group.isEmpty()) {
                    continue;
                }
                Instant now = Instant.now();
                Instant earliest = now;
                for (String n : group) {
                    Instant from = backfillFrom(n, now);
                    try {
                        out.add(collectOne(n, from, Instant.now(), "backfill"));
                    } finally {
                        // історію записано — джерело одразу повертається до регулярного оновлення
                        backfilling.remove(n);
                    }
                    earliest = from.isBefore(earliest) ? from : earliest;
                }
                lockedAnalyze(earliest, Instant.now());
            }
        } finally {
            backfilling.removeAll(todo);
        }
        return out;
    }

    private void lockedAnalyze(Instant from, Instant to) {
        analysisLock.lock();
        try {
            analyze(from, to);
        } finally {
            analysisLock.unlock();
            health.invalidate();
        }
    }

    /**
     * Перерахунок виявлення, злиття і сповіщень у вікні.
     *
     * @param from початок
     * @param to   кінець
     */
    public void analyze(Instant from, Instant to) {
        try {
            detection.detect(from, to, DetectorFactory.ALL);
            fusion.recompute(from, to, DetectorFactory.ALL, FusionFactory.ALL);
            alerts.evaluate(from);
        } catch (RuntimeException e) {
            log.error("Analysis failed for [{}, {}]: {}", from, to, e.getMessage(), e);
            FetchLog fl = new FetchLog("analysis", "analysis", from, to, Instant.now());
            fl.finish(FetchLog.Status.FAILED, 0, 0, e.toString());
            fetchLog.save(fl);
        }
    }

    private RunResult collectOne(String name, Instant from, Instant to, String mode) {
        SignalCollector c = collectors.get(name);
        FetchLog fl = fetchLog.save(new FetchLog(name, mode, from, to, Instant.now()));
        try {
            // мережеві запити — без блокування, щоб повільне джерело не затримувало інші
            CollectedBatch batch = c.collect(from, to, "backfill".equals(mode));
            int records;
            ingestLock.lock();
            try {
                records = ingest.ingest(batch, c.source(), from, to);
            } finally {
                ingestLock.unlock();
                health.invalidate();
            }
            String msg = batch.warnings().isEmpty() ? null
                    : batch.warnings().size() + " warnings: " + String.join("; ", batch.warnings());
            boolean failed = batch.size() == 0 && !batch.warnings().isEmpty();
            fl.finish(failed ? FetchLog.Status.FAILED : FetchLog.Status.OK, batch.requests(), records, msg);
            fetchLog.save(fl);
            return new RunResult(name, fl.getStatus(), records, batch.requests(), msg);
        } catch (RuntimeException e) {
            log.error("Collector {} failed: {}", name, e.getMessage(), e);
            fl.finish(FetchLog.Status.FAILED, 0, 0, e.toString());
            fetchLog.save(fl);
            return new RunResult(name, fl.getStatus(), 0, 0, e.toString());
        }
    }
}
