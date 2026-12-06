package ua.knm.netpulse.analytics;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.normalizer.IngestService;
import ua.knm.netpulse.normalizer.SeasonalBaseline;
import ua.knm.netpulse.normalizer.TimeSeriesAligner;
import ua.knm.netpulse.repository.OutageEventRepository;
import ua.knm.netpulse.repository.ProbeRepository;
import ua.knm.netpulse.repository.SignalPointRow;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.ui.HealthStatus;
import ua.knm.netpulse.ui.HumanFormatter;
import ua.knm.netpulse.web.dto.Dtos;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Подання даних для інтерфейсу: стан мережі в момент часу (карта, «програвач» історії),
 * часові ряди з нормалізацією, деталі узгодженої події.
 */
@Service
public class NetworkViewService {

    private final SignalStore store;
    private final HealthIndexService health;
    private final EntityRegistry registry;
    private final ProbeRepository probes;
    private final IngestService ingest;
    private final OutageEventRepository outages;
    private final NetPulseProperties props;
    private final HumanFormatter human;

    public NetworkViewService(SignalStore store, HealthIndexService health, EntityRegistry registry, ProbeRepository probes,
                              IngestService ingest, OutageEventRepository outages, NetPulseProperties props,
                              HumanFormatter human) {
        this.human = human;
        this.store = store;
        this.health = health;
        this.registry = registry;
        this.probes = probes;
        this.ingest = ingest;
        this.outages = outages;
        this.props = props;
    }

    /**
     * Стан мережі в момент часу.
     *
     * @param at       момент (null — поточний)
     * @param detector детектор
     * @param fusion   стратегія
     * @return знімок
     */
    @Transactional(readOnly = true)
    public Dtos.MapStateDto mapState(Instant at, String detector, String fusion) {
        Map<String, HealthIndexService.Health> h = health.compute(at);
        List<Dtos.EntityStateDto> entities = new ArrayList<>();
        for (MonitoredEntity e : registry.all()) {
            HealthIndexService.Health x = h.get(e.getKey());
            HealthStatus st = human.status(x == null ? null : x.index());
            entities.add(new Dtos.EntityStateDto(e.getKey(), e.getType().name(), e.getNameUk(),
                    x == null ? null : x.index(), x == null ? Map.of() : x.signals(), x == null ? null : x.latest(),
                    e.getLat(), e.getLon(), st.key(), human.label(st), x == null ? null : mainCause(x.signals()),
                    x == null ? null : human.relative(x.latest()), human.locative(e.getKey(), e.getNameUk())));
        }
        List<Dtos.ProbeStateDto> ps = new ArrayList<>();
        Map<Long, Boolean> states = at == null ? null : ingest.probeStatesAt(at);
        for (Probe p : probes.findAll()) {
            Boolean online;
            if (states == null) {
                online = "Connected".equals(p.getStatus()) ? Boolean.TRUE : "Disconnected".equals(p.getStatus()) ? Boolean.FALSE : null;
                // Датчик, відключений понад 7 діб, вважається виведеним з роботи і на карті не показується
                if (Boolean.FALSE.equals(online) && p.getStatusSince() != null
                        && p.getStatusSince().isBefore(Instant.now().minus(Duration.ofDays(7)))) {
                    online = null;
                }
            } else {
                online = states.get(p.getId());
            }
            if (online == null) {
                continue;
            }
            ps.add(new Dtos.ProbeStateDto(p.getId(), p.getLat(), p.getLon(), p.getRegionKey(), p.getAsn(), online));
        }
        Instant t = at == null ? Instant.now() : at;
        Instant latest = latestData();
        List<Dtos.OutageDto> active = outages.search(detector, fusion, t.minus(Duration.ofMinutes(30)), t, 0).stream()
                .map(o -> outageDto(o, latest)).toList();
        return new Dtos.MapStateDto(at, entities, ps, active);
    }

    /** @return момент найсвіжіших даних у сховищі (null — даних немає) */
    public Instant latestData() {
        return store.latestTs();
    }

    /**
     * Людське DTO збою.
     *
     * @param o      подія
     * @param latest момент найсвіжіших даних
     * @return DTO
     */
    public Dtos.OutageDto outageDto(OutageEvent o, Instant latest) {
        return Dtos.OutageDto.of(o, registry.displayName(o.getEntityKey()), human, latest);
    }

    /**
     * Сигнал, що найбільше впав відносно норми, — «головна причина» поганого стану.
     *
     * @param signals сигнал → відношення до норми (0..1)
     * @return текст або null, якщо всі сигнали в межах норми
     */
    String mainCause(Map<String, Double> signals) {
        return signals.entrySet().stream()
                .filter(e -> e.getValue() != null && e.getValue() < 0.9)
                .min(Map.Entry.comparingByValue())
                .map(e -> human.msg("map.tooltip.cause", human.signalName(e.getKey()), human.ofNormal(e.getValue())))
                .orElse(null);
    }

    /**
     * Часові ряди сутності.
     *
     * @param entity  ключ сутності
     * @param signals сигнали (порожньо — усі)
     * @param from    початок
     * @param to      кінець
     * @return ряди з нормалізованими значеннями (v / медіана того самого часу доби за 7 днів)
     */
    @Transactional(readOnly = true)
    public List<Dtos.SeriesDto> series(String entity, Set<String> signals, Instant from, Instant to) {
        if (registry.get(entity).isEmpty()) {
            throw new NoSuchElementException("Unknown entity: " + entity);
        }
        Duration grid = props.getGrid();
        Instant f = TimeSeriesAligner.floor(from, grid);
        Instant lookback = f.minus(Duration.ofDays(8));
        TimeSeriesAligner aligner = ingest.aligner();
        SeasonalBaseline baseline = SeasonalBaseline.standard();
        List<Dtos.SeriesDto> out = new ArrayList<>();
        for (SignalType st : SignalType.values()) {
            if (!signals.isEmpty() && !signals.contains(st.key())) {
                continue;
            }
            List<SignalPointRow> rows = store.load(entity, st.key(), lookback, to);
            if (rows.stream().noneMatch(r -> !r.ts().isBefore(f))) {
                continue;
            }
            double[] raw = aligner.toArray(rows, lookback, to);
            double[] hv = Arrays.stream(raw).map(st::healthValue).toArray();
            double[] norm = SeasonalBaseline.normalize(hv, baseline.median(hv));
            Map<Instant, Boolean> filled = rows.stream().collect(Collectors.toMap(SignalPointRow::ts, SignalPointRow::filled, (a, b) -> a));
            List<Dtos.PointDto> pts = new ArrayList<>();
            int offset = (int) Duration.between(lookback, f).dividedBy(grid);
            for (int i = offset; i < raw.length; i++) {
                if (Double.isNaN(raw[i])) {
                    continue;
                }
                Instant ts = lookback.plus(grid.multipliedBy(i));
                pts.add(new Dtos.PointDto(ts, raw[i], Double.isNaN(norm[i]) ? null : Math.round(norm[i] * 1000) / 1000.0,
                        filled.getOrDefault(ts, false)));
            }
            out.add(new Dtos.SeriesDto(entity, st.key(), st.source().name(), st.label(), pts,
                    human.signalName(st.key()), human.signalHint(st.key()), human.sourceName(st.source())));
        }
        return out;
    }

    /**
     * Деталі узгодженої події: внески джерел, відключені зонди, ряди всіх сигналів навколо інтервалу.
     *
     * @param id ідентифікатор
     * @return деталі
     */
    @Transactional(readOnly = true)
    public Dtos.OutageDetailDto outage(long id) {
        OutageEvent o = outages.findWithContributionsById(id).orElseThrow(() -> new NoSuchElementException("Outage " + id + " not found"));
        Duration pad = Duration.ofMinutes(Math.max(120, o.durationMinutes()));
        List<Dtos.SeriesDto> series = series(o.getEntityKey(), Set.of(), o.getStart().minus(pad), o.getEnd().plus(pad));
        List<Dtos.ProbeDto> off = new ArrayList<>();
        if (o.getOfflineProbeIds() != null && !o.getOfflineProbeIds().isBlank()) {
            List<Long> ids = Arrays.stream(o.getOfflineProbeIds().split(",")).map(Long::parseLong).toList();
            probes.findAllById(ids).forEach(p -> off.add(probeDto(p)));
        }
        return new Dtos.OutageDetailDto(outageDto(o, latestData()),
                o.getContributions().stream().map(c -> Dtos.ContributionDto.of(c, human)).toList(), off, series);
    }

    /**
     * DTO датчика з людськими назвами провайдера й області.
     *
     * @param p зонд
     * @return DTO
     */
    public Dtos.ProbeDto probeDto(Probe p) {
        String provider = p.getAsn() == null ? null
                : registry.get("AS" + p.getAsn()).map(e -> e.getNameUk()).orElse(human.msg("event.sensors.otherProvider"));
        String region = p.getRegionKey() == null ? null : registry.displayName(p.getRegionKey());
        return Dtos.ProbeDto.of(p, provider, region);
    }
}
