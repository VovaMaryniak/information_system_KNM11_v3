package ua.knm.netpulse.normalizer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.collector.dto.ProbeInfo;
import ua.knm.netpulse.collector.dto.ProbeStatusChange;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.collector.dto.SourceEventDraft;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.domain.SourceEvent;
import ua.knm.netpulse.repository.ProbeRepository;
import ua.knm.netpulse.repository.ProbeStatusEventRepository;
import ua.knm.netpulse.repository.SignalPointRow;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.repository.SourceEventRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Нормалізація і збереження результатів колекторів: геопривʼязка зондів, вирівнювання
 * рядів на сітку, агрегація зондів до сутностей і ідемпотентний запис (upsert),
 * завдяки чому повторне завантаження не створює дублікатів.
 */
@Service
public class IngestService {

    private static final Logger log = LoggerFactory.getLogger(IngestService.class);
    private static final Duration PROBE_DEAD_AFTER = Duration.ofDays(7);

    private final NetPulseProperties props;
    private final RegionDirectory regions;
    private final ProviderDirectory providers;
    private final ProbeRepository probeRepo;
    private final ProbeStatusEventRepository statusRepo;
    private final SourceEventRepository eventRepo;
    private final SignalStore signals;
    private final TimeSeriesAligner aligner;

    public IngestService(NetPulseProperties props, RegionDirectory regions, ProviderDirectory providers,
                         ProbeRepository probeRepo, ProbeStatusEventRepository statusRepo,
                         SourceEventRepository eventRepo, SignalStore signals) {
        this.props = props;
        this.regions = regions;
        this.providers = providers;
        this.probeRepo = probeRepo;
        this.statusRepo = statusRepo;
        this.eventRepo = eventRepo;
        this.signals = signals;
        this.aligner = new TimeSeriesAligner(props.getGrid(), 2);
    }

    /** @return вирівнювач з налаштованою сіткою */
    public TimeSeriesAligner aligner() {
        return aligner;
    }

    /**
     * Зберігає пакет даних колектора.
     *
     * @param batch  результат колектора
     * @param source джерело
     * @param from   початок вікна
     * @param to     кінець вікна
     * @return кількість збережених записів
     */
    @Transactional
    public int ingest(CollectedBatch batch, Source source, Instant from, Instant to) {
        int records = 0;
        if (!batch.probes().isEmpty()) {
            records += saveProbes(batch.probes());
        }
        if (!batch.statusChanges().isEmpty()) {
            records += saveStatusChanges(batch.statusChanges());
        }
        List<RawObservation> probeLevel = new ArrayList<>();
        Map<String, List<RawObservation>> series = new LinkedHashMap<>();
        for (RawObservation o : batch.observations()) {
            if (o.entityKey().startsWith("probe:")) {
                probeLevel.add(o);
            } else {
                series.computeIfAbsent(o.entityKey() + "|" + o.signal(), k -> new ArrayList<>()).add(o);
            }
        }
        List<SignalPointRow> rows = new ArrayList<>();
        for (List<RawObservation> s : series.values()) {
            SignalType type = SignalType.byKey(s.get(0).signal())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown signal " + s.get(0).signal()));
            rows.addAll(aligner.align(s, type, source));
        }
        if (!probeLevel.isEmpty()) {
            Map<Long, Probe> probes = probeRepo.findAll().stream().collect(Collectors.toMap(Probe::getId, Function.identity()));
            rows.addAll(new ProbeAggregator(props.getGrid(), props.getCountry(), Set.copyOf(providers.asns()))
                    .aggregate(probeLevel, probes));
        }
        records += signals.upsert(rows);
        records += saveNativeEvents(batch.events(), source);
        if (!batch.statusChanges().isEmpty()) {
            records += rebuildAtlasAvailability(from, to);
        }
        log.info("Ingested {} records from {} ({} observations, {} events)", records, batch.collector(),
                batch.observations().size(), batch.events().size());
        return records;
    }

    private int saveProbes(List<ProbeInfo> infos) {
        Instant now = Instant.now();
        List<Probe> toSave = new ArrayList<>();
        for (ProbeInfo i : infos) {
            Probe p = probeRepo.findById(i.id()).orElseGet(() -> new Probe(i.id()));
            p.setAsn(i.asn());
            p.setLat(i.lat());
            p.setLon(i.lon());
            if (i.lat() != null && i.lon() != null) {
                p.setRegionKey(regions.locate(i.lat(), i.lon()).orElse(null));
            }
            p.setStatus(i.status());
            p.setStatusSince(i.statusSince());
            p.setLastConnected(i.lastConnected());
            p.setDescription(i.description() == null ? null : i.description().substring(0, Math.min(250, i.description().length())));
            p.setAnchor(i.anchor());
            p.setUpdatedAt(now);
            toSave.add(p);
        }
        probeRepo.saveAll(toSave);
        return toSave.size();
    }

    private int saveStatusChanges(List<ProbeStatusChange> changes) {
        Set<String> seen = new HashSet<>();
        List<ProbeStatusEvent> fresh = new ArrayList<>();
        for (ProbeStatusChange c : changes) {
            String k = c.probeId() + "|" + c.ts() + "|" + c.origin();
            if (!seen.add(k) || statusRepo.existsByProbeIdAndTsAndOrigin(c.probeId(), c.ts(), c.origin())) {
                continue;
            }
            fresh.add(new ProbeStatusEvent(c.probeId(), c.ts(), c.connected(), c.origin()));
        }
        statusRepo.saveAll(fresh);
        return fresh.size();
    }

    private int saveNativeEvents(List<SourceEventDraft> drafts, Source source) {
        int n = 0;
        for (SourceEventDraft d : drafts) {
            var existing = eventRepo.findBySourceAndEntityKeyAndSignalAndDetectorAndStart(source, d.entityKey(), d.signal(),
                    d.detector(), d.start());
            if (existing.isPresent()) {
                continue;
            }
            SourceEvent e = new SourceEvent(source, d.entityKey(), d.signal(), d.detector(), d.start(), d.end(),
                    Math.max(0, Math.min(1, d.score() <= 1 ? d.score() : 1)));
            e.setScore(d.score());
            eventRepo.save(e);
            n++;
        }
        return n;
    }

    /**
     * Перебудовує сигнал «частка онлайн-зондів» за вікно з усієї відомої історії подій.
     *
     * @return кількість записаних точок
     */
    @Transactional
    public int rebuildAtlasAvailability(Instant from, Instant to) {
        List<Probe> probes = probeRepo.findAll();
        List<ProbeStatusEvent> events = statusRepo.findByTsBetweenOrderByTs(Instant.EPOCH, to);
        AtlasAvailabilityBuilder b = new AtlasAvailabilityBuilder(props.getGrid(), PROBE_DEAD_AFTER, props.getCountry(),
                providers.asns());
        Instant now = TimeSeriesAligner.floor(Instant.now(), props.getGrid());
        Instant end = to.isAfter(now) ? now : to;
        return signals.upsert(b.build(probes, events, from, end));
    }

    /**
     * Зонди, що були офлайн у інтервалі, для сутності (область/ASN/країна).
     *
     * @param entityKey ключ сутності
     * @return ідентифікатори зондів
     */
    @Transactional(readOnly = true)
    public Set<Long> offlineProbes(String entityKey, Instant from, Instant to) {
        Set<Long> ids = probeRepo.findAll().stream().filter(p -> belongs(p, entityKey)).map(Probe::getId)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Set.of();
        }
        List<ProbeStatusEvent> evs = statusRepo.findByTsBetweenOrderByTs(Instant.EPOCH, to).stream()
                .filter(e -> ids.contains(e.getProbeId())).toList();
        return new AtlasAvailabilityBuilder(props.getGrid(), PROBE_DEAD_AFTER, props.getCountry(), providers.asns())
                .offlineDuring(evs, from, to);
    }

    /**
     * Стан зондів у момент часу, відновлений з історії підключень.
     *
     * @param at момент
     * @return id зонда → онлайн (null — стан невідомий або зонд покинутий)
     */
    @Transactional(readOnly = true)
    public Map<Long, Boolean> probeStatesAt(Instant at) {
        Map<Long, List<ProbeStatusEvent>> byProbe = new LinkedHashMap<>();
        for (ProbeStatusEvent e : statusRepo.findByTsBetweenOrderByTs(Instant.EPOCH, at.plus(Duration.ofDays(30)))) {
            byProbe.computeIfAbsent(e.getProbeId(), k -> new ArrayList<>()).add(e);
        }
        AtlasAvailabilityBuilder b = new AtlasAvailabilityBuilder(props.getGrid(), PROBE_DEAD_AFTER, props.getCountry(), providers.asns());
        Map<Long, Boolean> out = new LinkedHashMap<>();
        long t = at.getEpochSecond();
        byProbe.forEach((id, evs) -> {
            double f = b.connectedFraction(b.segments(evs, Math.max(t, Instant.now().getEpochSecond())), t - props.getGrid().getSeconds(), t);
            out.put(id, Double.isNaN(f) ? null : f >= 0.5);
        });
        return out;
    }

    /**
     * Чи належить зонд сутності.
     *
     * @return true, якщо зонд у країні/області/ASN
     */
    public boolean belongs(Probe p, String entityKey) {
        if (entityKey.equals(props.getCountry())) {
            return true;
        }
        if (entityKey.startsWith("AS")) {
            return p.getAsn() != null && entityKey.equals(ProviderDirectory.key(p.getAsn()));
        }
        return entityKey.equals(p.getRegionKey());
    }
}
