package ua.knm.netpulse.fusion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.EventContribution;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.normalizer.AtlasAvailabilityBuilder;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.normalizer.IngestService;
import ua.knm.netpulse.normalizer.ProviderDirectory;
import ua.knm.netpulse.repository.OutageEventRepository;
import ua.knm.netpulse.repository.ProbeRepository;
import ua.knm.netpulse.repository.ProbeStatusEventRepository;
import ua.knm.netpulse.repository.SourceEventRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Зводить події джерел у {@link OutageEvent} для кожної комбінації «детектор × стратегія злиття».
 * Ключ події детермінований ({@code fusion|detector|entity|start}), тож повторний запуск
 * оновлює наявні записи замість створення дублікатів.
 */
@Service
public class FusionService {

    private static final Logger log = LoggerFactory.getLogger(FusionService.class);

    private final SourceEventRepository sourceEvents;
    private final OutageEventRepository outages;
    private final ProbeRepository probes;
    private final ProbeStatusEventRepository statusEvents;
    private final EntityRegistry registry;
    private final IngestService ingest;
    private final ProviderDirectory providers;
    private final NetPulseProperties props;

    public FusionService(SourceEventRepository sourceEvents, OutageEventRepository outages, ProbeRepository probes,
                         ProbeStatusEventRepository statusEvents, EntityRegistry registry, IngestService ingest,
                         ProviderDirectory providers, NetPulseProperties props) {
        this.sourceEvents = sourceEvents;
        this.outages = outages;
        this.probes = probes;
        this.statusEvents = statusEvents;
        this.registry = registry;
        this.ingest = ingest;
        this.providers = providers;
        this.props = props;
    }

    /** @return ваги джерел з конфігурації */
    public Map<Source, Double> weights() {
        Map<Source, Double> w = new EnumMap<>(Source.class);
        props.getDetection().getSourceWeights().forEach((k, v) -> w.put(Source.parse(k), v));
        return w;
    }

    /** @return кластеризатор з конфігурації */
    public EventClusterer clusterer() {
        return new EventClusterer(EventClusterer.Mode.TOLERANCE, props.getDetection().getTolerance(), props.getDetection().getMinIou());
    }

    /**
     * Перераховує узгоджені події для всіх комбінацій у вікні.
     *
     * @param from      початок вікна
     * @param to        кінець вікна
     * @param detectors детектори
     * @param fusions   стратегії
     * @return кількість збережених подій
     */
    @Transactional
    public int recompute(Instant from, Instant to, List<String> detectors, List<String> fusions) {
        Instant loadFrom = from.minus(Duration.ofDays(2));
        List<Probe> allProbes = probes.findAll();
        List<ProbeStatusEvent> allStatus = statusEvents.findByTsBetweenOrderByTs(Instant.EPOCH, to.plus(Duration.ofDays(1)));
        AtlasAvailabilityBuilder probeState = new AtlasAvailabilityBuilder(props.getGrid(), Duration.ofDays(7),
                props.getCountry(), providers.asns());
        int saved = 0;
        for (String det : detectors) {
            List<EventView> views = sourceEvents.findOverlapping(det, loadFrom, to).stream().map(EventView::of).toList();
            List<FusedEvent> clusters = clusterer().cluster(views);
            for (String fu : fusions) {
                EventFusionStrategy strategy = FusionFactory.create(fu, weights(), props.getDetection().getWeightedThreshold());
                List<FusedEvent> selected = strategy.select(clusters).stream().filter(c -> !c.end().isBefore(from)).toList();
                saved += persist(det, fu, from, selected, allProbes, allStatus, probeState);
            }
        }
        log.info("Fusion: {} outage events saved in [{}, {}]", saved, from, to);
        return saved;
    }

    private int persist(String det, String fu, Instant from, List<FusedEvent> selected, List<Probe> allProbes,
                        List<ProbeStatusEvent> allStatus, AtlasAvailabilityBuilder probeState) {
        Set<String> keep = new HashSet<>();
        List<OutageEvent> toSave = new ArrayList<>();
        for (FusedEvent c : selected) {
            String key = fu + "|" + det + "|" + c.entityKey() + "|" + c.start().getEpochSecond();
            keep.add(key);
            OutageEvent o = outages.findByEventKey(key).orElse(null);
            if (o == null) {
                o = new OutageEvent(key, c.entityKey(), det, fu, c.start(), c.end());
            } else {
                o.setEnd(c.end());
                o.getContributions().clear();
            }
            fill(o, c, allProbes, allStatus, probeState, selected);
            toSave.add(o);
        }
        // події стратегії, що зникли після перерахунку
        for (OutageEvent old : outages.findStartingFrom(det, fu, from.minus(Duration.ofDays(2)))) {
            if (!old.getEnd().isBefore(from) && !keep.contains(old.getEventKey())) {
                outages.delete(old);
            }
        }
        outages.saveAll(toSave);
        return toSave.size();
    }

    private void fill(OutageEvent o, FusedEvent c, List<Probe> allProbes, List<ProbeStatusEvent> allStatus,
                      AtlasAvailabilityBuilder probeState, List<FusedEvent> all) {
        Instant start = c.start();
        for (EventView m : c.members()) {
            o.addContribution(new EventContribution(m.id(), m.source(), m.signal(), m.entityKey(), m.start(), m.end(),
                    m.depth(), Duration.between(start, m.start()).toMinutes()));
        }
        Set<Long> ids = allProbes.stream().filter(p -> ingest.belongs(p, c.entityKey())).map(Probe::getId).collect(Collectors.toSet());
        Set<Long> offline = ids.isEmpty() ? Set.of()
                : probeState.offlineDuring(allStatus.stream().filter(e -> ids.contains(e.getProbeId())).toList(), c.start(), c.end());
        int probesOffline = Math.max(offline.size(), c.probesOffline());
        o.setProbesOffline(probesOffline);
        o.setOfflineProbeIds(offline.stream().limit(200).map(String::valueOf).collect(Collectors.joining(",")));
        o.setSourceCount(c.sources().size());
        o.setSignalCount(c.signals().size());
        o.setDepth(Math.round(c.depth() * 1000) / 1000.0);
        o.setFirstSource(c.firstSource());
        o.setConfidence(ConfidenceScorer.score(c.sources().size(), c.signals().size(), c.depth(), c.duration().toMinutes(),
                c.probesOffline() > 0 ? probesOffline : 0));
        String related = all.stream()
                .filter(x -> x != c && registry.related(x.entityKey(), c.entityKey()) && !x.entityKey().equals(c.entityKey()))
                .filter(x -> IntervalMath.overlaps(x.start(), x.end(), c.start(), c.end(), props.getDetection().getTolerance()))
                .map(FusedEvent::entityKey).distinct().sorted().limit(40).collect(Collectors.joining(","));
        o.setRelatedEntities(related.isEmpty() ? null : related);
    }
}
