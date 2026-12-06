package ua.knm.netpulse.analytics;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.domain.FetchLog;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.repository.FetchLogRepository;
import ua.knm.netpulse.repository.OutageEventRepository;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.ui.HealthStatus;
import ua.knm.netpulse.ui.HumanFormatter;
import ua.knm.netpulse.web.dto.Dtos;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import ua.knm.netpulse.scheduler.PipelineService;

/**
 * Зведення для сторінки «Що зараз»: речення-підсумок, картки (стан України, активні збої,
 * найстабільніший і найпроблемніший провайдер за тиждень, час оновлення), активні збої
 * від найсерйозніших і попередження про недоступні джерела. Один запит — уся сторінка.
 */
@Service
public class OverviewService {

    /** Картка загального стану. */
    public record StatusCard(String statusKey, String statusLabel, String statusHint, Double index, String indexText) {
    }

    /** Картка провайдера. */
    public record ProviderCard(String key, String name, String statusKey, String statusLabel, double availabilityPct,
                               String availabilityText, int outages, String outagesText, String downtimeText) {
    }

    /** Попередження про джерело даних. */
    public record SourceWarning(String source, String sourceName, String text, Instant lastData) {
    }

    /**
     * Територія або провайдер зі станом гіршим за «Норма», для яких ще немає підтвердженого збою
     * (наприклад, просів лише один показник або падіння триває менше 20 хвилин).
     */
    public record Degraded(String key, String name, String entityType, String statusKey, String statusLabel,
                           double index, String mainCause, String latestText) {
    }

    /** Відповідь для сторінки «Що зараз». */
    public record Overview(Instant generatedAt, String summaryText, String problemsText, int regionsOk,
                           int regionsWithData, StatusCard country, int activeOutages, String activeText,
                           ProviderCard bestProvider, ProviderCard worstProvider, Instant lastUpdate,
                           String lastUpdateText, String lastUpdateExact, List<Dtos.OutageDto> active,
                           List<SourceWarning> warnings, String loadingText, List<Degraded> degraded) {
    }

    /** Колектор → джерело, сигнал «останніх даних», допустима давність успішного запуску. */
    private record CollectorInfo(Source source, String signal, Duration maxAge) {
    }

    private static final Map<String, CollectorInfo> COLLECTORS = new LinkedHashMap<>();

    static {
        COLLECTORS.put("ioda", new CollectorInfo(Source.IODA, "ioda.bgp", Duration.ofHours(1)));
        COLLECTORS.put("atlas", new CollectorInfo(Source.ATLAS, "atlas.online", Duration.ofHours(1)));
        COLLECTORS.put("atlas-ping", new CollectorInfo(Source.ATLAS, "atlas.online", Duration.ofHours(2)));
        COLLECTORS.put("ripestat", new CollectorInfo(Source.RIPESTAT, "ripe.prefixes", Duration.ofHours(3)));
    }

    private final HealthIndexService health;
    private final OutageAnalyticsService analytics;
    private final OutageEventRepository outages;
    private final NetworkViewService view;
    private final EntityRegistry registry;
    private final FetchLogRepository fetchLog;
    private final SignalStore store;
    private final NetPulseProperties props;
    private final HumanFormatter human;
    private final PipelineService pipeline;

    public OverviewService(HealthIndexService health, OutageAnalyticsService analytics, OutageEventRepository outages,
                           NetworkViewService view, EntityRegistry registry, FetchLogRepository fetchLog,
                           SignalStore store, NetPulseProperties props, HumanFormatter human,
                           PipelineService pipeline) {
        this.health = health;
        this.analytics = analytics;
        this.outages = outages;
        this.view = view;
        this.registry = registry;
        this.fetchLog = fetchLog;
        this.store = store;
        this.props = props;
        this.human = human;
        this.pipeline = pipeline;
    }

    /**
     * Погіршення без підтвердженого збою: області й провайдери зі статусом гіршим за «Норма»,
     * для яких немає активного збою. Від найгіршого.
     */
    List<Degraded> degraded(Map<String, HealthIndexService.Health> h, List<Dtos.OutageDto> active) {
        Set<String> withOutage = new java.util.HashSet<>();
        active.forEach(o -> withOutage.add(o.entity()));
        List<Degraded> out = new ArrayList<>();
        for (EntityType type : List.of(EntityType.REGION, EntityType.ASN)) {
            for (MonitoredEntity e : registry.byType(type)) {
                HealthIndexService.Health x = h.get(e.getKey());
                if (x == null || withOutage.contains(e.getKey())) {
                    continue;
                }
                HealthStatus st = human.status(x.index());
                if (st == HealthStatus.OK || st == HealthStatus.NO_DATA) {
                    continue;
                }
                out.add(new Degraded(e.getKey(), e.getNameUk(), type.name(), st.key(), human.label(st), x.index(),
                        view.mainCause(x.signals()), human.relative(x.latest())));
            }
        }
        out.sort(Comparator.comparingDouble(Degraded::index).thenComparing(Degraded::key));
        return out;
    }

    /**
     * @return повідомлення про перше завантаження історії або null, якщо воно не триває
     */
    String loadingText() {
        Set<String> loading = pipeline.backfilling();
        if (loading.isEmpty()) {
            return null;
        }
        List<String> names = COLLECTORS.entrySet().stream().filter(e -> loading.contains(e.getKey()))
                .map(e -> human.sourceName(e.getValue().source())).distinct().toList();
        return human.msg("now.loading", props.getHistoryDays(), String.join(", ", names));
    }

    /**
     * @return зведення на поточний момент
     */
    @Transactional(readOnly = true)
    public Overview overview() {
        Instant now = human.now();
        String det = props.getDetection().getDefaultDetector();
        String fus = props.getDetection().getDefaultFusion();
        double minConf = props.getUi().getPublicMinConfidence();
        Map<String, HealthIndexService.Health> h = health.compute(null);

        // області: скільки в нормі, де проблеми
        int withData = 0;
        int ok = 0;
        List<MonitoredEntity> problems = new ArrayList<>();
        for (MonitoredEntity e : registry.byType(EntityType.REGION)) {
            HealthStatus st = human.status(index(h, e.getKey()));
            if (st == HealthStatus.NO_DATA) {
                continue;
            }
            withData++;
            if (st == HealthStatus.OK) {
                ok++;
            } else {
                problems.add(e);
            }
        }
        problems.sort(Comparator.comparingDouble((MonitoredEntity e) -> index(h, e.getKey())).thenComparing(MonitoredEntity::getKey));
        String summary;
        String loading = loadingText();
        if (withData == 0) {
            summary = human.msg(loading != null ? "now.summary.loading" : "now.summary.noData");
        } else if (ok == withData) {
            summary = human.msg("now.summary.allOk", withData);
        } else {
            summary = human.msg("now.summary.partial", ok, withData, human.plural(withData, "region.gen"));
        }
        String problemsText = problems.isEmpty() ? null : human.msg("now.summary.problems",
                String.join(", ", problems.stream().map(e -> human.shortName(e.getKey(), e.getNameUk())).toList()));

        // Україна загалом
        Double uaIndex = h.containsKey(props.getCountry()) ? h.get(props.getCountry()).index() : null;
        HealthStatus uaSt = human.status(uaIndex);
        StatusCard country = new StatusCard(uaSt.key(), human.label(uaSt), human.msg("status." + uaSt.key() + ".hint"),
                uaIndex, uaIndex == null ? null : human.msg("value.index", Math.round(uaIndex)));

        // активні збої
        Instant latest = store.latestTs();
        List<Dtos.OutageDto> active = outages.search(det, fus, now.minus(Duration.ofDays(7)), now, minConf).stream()
                .filter(o -> human.isOngoing(o.getEnd(), latest))
                .map(o -> view.outageDto(o, latest))
                .sorted(Comparator.comparingInt(Dtos.OutageDto::severity).reversed()
                        .thenComparing(Comparator.comparingDouble(Dtos.OutageDto::depth).reversed())
                        .thenComparing(Comparator.comparingDouble(Dtos.OutageDto::confidence).reversed()))
                .toList();

        // провайдери за тиждень
        List<OutageAnalyticsService.EntityStats> prov = analytics.entityStats(EntityType.ASN, det, fus,
                now.minus(Duration.ofDays(7)), now, minConf);
        // найстабільніший — лише серед провайдерів, для яких є свіжі дані
        ProviderCard best = prov.stream().filter(x -> x.healthIndex() != null)
                .max(Comparator.comparingDouble(OutageAnalyticsService.EntityStats::availabilityPct)
                        .thenComparing(Comparator.comparingInt(OutageAnalyticsService.EntityStats::outages).reversed()))
                .map(this::card).orElse(null);
        ProviderCard worst = prov.stream().filter(s -> s.outages() > 0)
                .min(Comparator.comparingDouble(OutageAnalyticsService.EntityStats::availabilityPct))
                .map(this::card).orElse(null);

        // останнє оновлення
        Instant lastUpdate = COLLECTORS.keySet().stream()
                .map(c -> fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc(c, FetchLog.Status.OK.name()))
                .flatMap(Optional::stream).map(FetchLog::getFinishedAt).filter(x -> x != null)
                .max(Comparator.naturalOrder()).orElse(latest);

        return new Overview(now, summary, problemsText, ok, withData, country, active.size(),
                active.isEmpty() ? human.msg("now.card.active.none") : human.count(active.size(), "outage"),
                best, worst, lastUpdate, lastUpdate == null ? "—" : human.relative(lastUpdate),
                lastUpdate == null ? "—" : human.dateTime(lastUpdate), active, warnings(now), loading,
                degraded(h, active));
    }

    private static double index(Map<String, HealthIndexService.Health> h, String key) {
        HealthIndexService.Health x = h.get(key);
        return x == null ? Double.NaN : x.index();
    }

    private ProviderCard card(OutageAnalyticsService.EntityStats s) {
        return new ProviderCard(s.entityKey(), s.name(), s.statusKey(), s.statusLabel(), s.availabilityPct(),
                s.availabilityText(), s.outages(), s.outagesText(), s.downtimeText());
    }

    /**
     * Попередження: останній запуск колектора завершився помилкою або успішних запусків давно не було.
     *
     * @param now поточний момент
     * @return по одному попередженню на джерело
     */
    List<SourceWarning> warnings(Instant now) {
        Map<Source, SourceWarning> out = new LinkedHashMap<>();
        Set<String> loading = pipeline.backfilling();
        COLLECTORS.forEach((name, info) -> {
            if (loading.contains(name)) {
                return; // історія ще завантажується — про це окреме повідомлення
            }
            Optional<FetchLog> last = fetchLog.findFirstByCollectorOrderByStartedAtDesc(name);
            if (last.isEmpty() || FetchLog.Status.RUNNING.name().equals(last.get().getStatus())) {
                return;
            }
            Optional<FetchLog> lastOk = fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc(name, FetchLog.Status.OK.name());
            boolean failed = FetchLog.Status.FAILED.name().equals(last.get().getStatus());
            boolean stale = lastOk.isEmpty() || lastOk.get().getFinishedAt() == null
                    || lastOk.get().getFinishedAt().isBefore(now.minus(info.maxAge()));
            if ((failed || stale) && !out.containsKey(info.source())) {
                Instant lastData = store.latestTs(info.signal());
                String src = human.sourceName(info.source());
                String text = lastData == null ? human.msg("source.unavailableNoData", src)
                        : human.msg("source.unavailable", src, human.dateTime(lastData));
                out.put(info.source(), new SourceWarning(info.source().name(), src, text, lastData));
            }
        });
        return new ArrayList<>(out.values());
    }
}
