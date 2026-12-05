package ua.knm.netpulse.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ua.knm.netpulse.analytics.AlertService;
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
    private final ReentrantLock lock = new ReentrantLock();

    public PipelineService(List<SignalCollector> collectors, IngestService ingest, DetectionService detection,
                           FusionService fusion, AlertService alerts, FetchLogRepository fetchLog, NetPulseProperties props) {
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

    /**
     * Інкрементальний збір останніх даних (з перекриттям) і подальший аналіз.
     *
     * @param names колектори
     * @return результати
     */
    public List<RunResult> runIncremental(List<String> names) {
        Instant now = Instant.now();
        List<RunResult> out = new ArrayList<>();
        lock.lock();
        try {
            for (String n : names) {
                Instant from = fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc(n, FetchLog.Status.OK.name())
                        .map(FetchLog::getWindowTo).orElse(now.minus(Duration.ofDays(1)))
                        .minus(props.getScheduler().getOverlap());
                Instant earliest = now.minus(Duration.ofDays(props.getHistoryDays()));
                out.add(collectOne(n, from.isBefore(earliest) ? earliest : from, now, "incremental"));
            }
            analyze(now.minus(Duration.ofDays(props.getDetection().getRecomputeDays())), now);
        } finally {
            lock.unlock();
        }
        return out;
    }

    /**
     * Завантаження історії (за замовчуванням 90 днів) для всіх колекторів, яким вона ще не завантажена.
     *
     * @param force перезавантажити навіть якщо вже виконано
     * @return результати
     */
    public List<RunResult> runBackfill(boolean force) {
        Instant now = Instant.now();
        List<RunResult> out = new ArrayList<>();
        lock.lock();
        try {
            Instant earliest = null;
            for (SignalCollector c : collectors.values()) {
                if (!force && fetchLog.existsByCollectorAndModeAndStatus(c.name(), "backfill", FetchLog.Status.OK.name())) {
                    continue;
                }
                int days = c.maxHistoryDays(props.getHistoryDays());
                Instant from = TimeSeriesAligner.floor(now.minus(Duration.ofDays(days)), Duration.ofHours(1));
                out.add(collectOne(c.name(), from, now, "backfill"));
                earliest = earliest == null || from.isBefore(earliest) ? from : earliest;
            }
            if (earliest != null) {
                analyze(earliest, now);
            }
        } finally {
            lock.unlock();
        }
        return out;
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
            CollectedBatch batch = c.collect(from, to, "backfill".equals(mode));
            int records = ingest.ingest(batch, c.source(), from, to);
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
