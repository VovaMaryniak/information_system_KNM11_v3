package ua.knm.netpulse.detection;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.SourceEvent;
import ua.knm.netpulse.normalizer.IngestService;
import ua.knm.netpulse.normalizer.TimeSeriesAligner;
import ua.knm.netpulse.repository.SignalPointRow;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.repository.SourceEventRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Запускає всі детектори на вирівняних рядах і зберігає знайдені аномалії як
 * {@link SourceEvent}. Перерахунок ідемпотентний: події детектора, що закінчуються
 * у вікні перерахунку, видаляються і створюються заново.
 */
@Service
public class DetectionService {

    private static final Logger log = LoggerFactory.getLogger(DetectionService.class);
    /** Історія, потрібна для базового рівня (7 днів + запас). */
    public static final Duration LOOKBACK = Duration.ofDays(8);

    private final SignalStore store;
    private final SourceEventRepository events;
    private final IngestService ingest;
    private final NetPulseProperties props;

    public DetectionService(SignalStore store, SourceEventRepository events, IngestService ingest, NetPulseProperties props) {
        this.store = store;
        this.events = events;
        this.ingest = ingest;
        this.props = props;
    }

    /**
     * Завантажує всі ряди у вікні у вигляді щільних масивів.
     *
     * @return ряди
     */
    public List<SeriesView> loadSeries(Instant from, Instant to) {
        TimeSeriesAligner aligner = ingest.aligner();
        Instant start = TimeSeriesAligner.floor(from, props.getGrid());
        List<SeriesView> out = new ArrayList<>();
        for (Map.Entry<String, List<SignalPointRow>> e : store.loadAll(start, to).entrySet()) {
            List<SignalPointRow> rows = e.getValue();
            Optional<SignalType> st = SignalType.byKey(rows.get(0).signal());
            if (st.isEmpty()) {
                continue;
            }
            out.add(new SeriesView(rows.get(0).entityKey(), st.get(), start, props.getGrid(), aligner.toArray(rows, start, to)));
        }
        return out;
    }

    /**
     * Виявляє аномалії всіма методами у вікні [from, to].
     *
     * @param from      початок вікна оцінювання
     * @param to        кінець
     * @param detectors ідентифікатори методів
     * @return кількість збережених подій
     */
    @Transactional
    public int detect(Instant from, Instant to, List<String> detectors) {
        List<SeriesView> series = loadSeries(from.minus(LOOKBACK), to);
        int saved = 0;
        for (String id : detectors) {
            AnomalyDetector det = DetectorFactory.create(id, props.getDetection().getParams());
            events.deleteByDetectorEndingFrom(id, from);
            List<SourceEvent> batch = new ArrayList<>();
            for (SeriesView s : series) {
                if (!s.signal().detectable()) {
                    continue;
                }
                batch.addAll(toEvents(s, det, s.indexOf(from)));
            }
            events.saveAll(batch);
            saved += batch.size();
            log.info("Detector {}: {} events in [{}, {}]", id, batch.size(), from, to);
        }
        return saved;
    }

    /**
     * Перетворює аномалії ряду на події джерела.
     *
     * @return події
     */
    List<SourceEvent> toEvents(SeriesView s, AnomalyDetector det, int evalFrom) {
        List<SourceEvent> out = new ArrayList<>();
        for (Anomaly a : det.detect(s.health(), Math.max(0, evalFrom))) {
            SourceEvent e = new SourceEvent(s.signal().source(), s.entityKey(), s.signal().key(), det.id(),
                    s.timeAt(a.start()), s.timeAt(a.end()), a.depth());
            e.setMinValue(Double.isNaN(a.minValue()) ? null : a.minValue());
            e.setBaselineValue(Double.isNaN(a.expected()) ? null : a.expected());
            e.setScore(Double.isNaN(a.score()) ? null : a.score());
            if (s.signal() == SignalType.ATLAS_ONLINE) {
                e.setProbesOffline(ingest.offlineProbes(s.entityKey(), e.getStart(), e.getEnd()).size());
            }
            out.add(e);
        }
        return out;
    }

    /**
     * Нормалізований ряд (v / звичайний рівень) для графіків.
     *
     * @return карта «entity|signal» → нормалізовані значення
     */
    public Map<String, double[]> normalized(List<SeriesView> series) {
        Map<String, double[]> out = new LinkedHashMap<>();
        var baseline = ua.knm.netpulse.normalizer.SeasonalBaseline.standard();
        for (SeriesView s : series) {
            double[] h = s.health();
            out.put(s.entityKey() + "|" + s.signal().key(),
                    ua.knm.netpulse.normalizer.SeasonalBaseline.normalize(h, baseline.median(h)));
        }
        return out;
    }
}
