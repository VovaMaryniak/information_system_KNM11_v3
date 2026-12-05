package ua.knm.netpulse.experiments;

import ua.knm.netpulse.detection.Anomaly;
import ua.knm.netpulse.detection.AnomalyDetector;
import ua.knm.netpulse.detection.DetectorFactory;
import ua.knm.netpulse.detection.SeriesView;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.fusion.EventClusterer;
import ua.knm.netpulse.fusion.EventView;
import ua.knm.netpulse.fusion.FusedEvent;
import ua.knm.netpulse.normalizer.AtlasAvailabilityBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Запуск детекторів на рядах знімка (паралельно по рядах) без бази даних.
 */
public final class DetectionRunner {

    private final Snapshot snapshot;
    private final List<ProbeStatusEvent> probeEvents;
    private final AtlasAvailabilityBuilder probeState;

    public DetectionRunner(Snapshot snapshot) {
        this.snapshot = snapshot;
        this.probeEvents = snapshot.probeEvents().stream()
                .map(a -> new ProbeStatusEvent(a[0], Instant.ofEpochSecond(a[1]), a[2] == 1, "SNAPSHOT")).toList();
        this.probeState = new AtlasAvailabilityBuilder(snapshot.grid(), Duration.ofDays(7), "UA", List.of());
    }

    /**
     * @param detectorId метод
     * @param params     параметри
     * @param series     ряди (можуть бути модифіковані синтетичними падіннями)
     * @param evalFrom   початок оцінювання (раніше — історія для базового рівня)
     * @return події джерел
     */
    public List<EventView> detect(String detectorId, Map<String, Double> params, Collection<SeriesView> series, Instant evalFrom) {
        AnomalyDetector det = DetectorFactory.create(detectorId, params);
        return series.parallelStream()
                .filter(s -> s.signal().detectable())
                .flatMap(s -> {
                    List<EventView> out = new ArrayList<>();
                    for (Anomaly a : det.detect(s.health(), Math.max(0, s.indexOf(evalFrom)))) {
                        Instant st = s.timeAt(a.start());
                        Instant en = s.timeAt(a.end());
                        int probes = s.signal() == SignalType.ATLAS_ONLINE ? offlineProbes(s.entityKey(), st, en) : 0;
                        out.add(new EventView(null, s.signal().source(), s.entityKey(), s.signal().key(), st, en, a.depth(), probes));
                    }
                    return out.stream();
                })
                .toList();
    }

    /** @return кількість зондів сутності, відключених у інтервалі */
    public int offlineProbes(String entity, Instant from, Instant to) {
        Set<Long> ids = snapshot.probes().entrySet().stream()
                .filter(e -> belongs(e.getValue(), entity)).map(Map.Entry::getKey).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return 0;
        }
        return probeState.offlineDuring(probeEvents.stream().filter(e -> ids.contains(e.getProbeId())).toList(), from, to).size();
    }

    /** @return кількість зондів сутності, що мають історію підключень */
    public long probeCount(String entity) {
        Set<Long> withHistory = probeEvents.stream().map(ProbeStatusEvent::getProbeId).collect(Collectors.toSet());
        return snapshot.probes().entrySet().stream()
                .filter(e -> withHistory.contains(e.getKey()) && belongs(e.getValue(), entity)).count();
    }

    static boolean belongs(String[] asnRegion, String entity) {
        if ("UA".equals(entity)) {
            return true;
        }
        if (entity.startsWith("AS")) {
            return entity.substring(2).equals(asnRegion[0]);
        }
        return entity.equals(asnRegion[1]);
    }

    /**
     * Перетворює кластери на інтервали для оцінювання.
     *
     * @param clusters кластери
     * @param origin   мітка
     * @return інтервали
     */
    public static List<Interval> intervals(List<FusedEvent> clusters, String origin) {
        return clusters.stream().map(c -> new Interval(c.entityKey(), c.start(), c.end(), origin,
                String.join("+", c.signals()))).toList();
    }

    /** @return кластеризатор за замовчуванням (±30 хв) */
    public static EventClusterer clusterer() {
        return EventClusterer.defaults();
    }
}
