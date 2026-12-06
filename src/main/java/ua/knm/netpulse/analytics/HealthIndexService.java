package ua.knm.netpulse.analytics;

import org.springframework.stereotype.Service;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.normalizer.SeasonalBaseline;
import ua.knm.netpulse.normalizer.TimeSeriesAligner;
import ua.knm.netpulse.repository.SignalPointRow;
import ua.knm.netpulse.repository.SignalStore;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Індекс «здоров'я» мережі (0–100) для країни, областей і провайдерів у заданий момент.
 * <p>
 * Для кожного сигналу береться останнє значення у вікні актуальності і порівнюється
 * зі «звичайним» рівнем (медіана того самого часу доби за попередні 7 днів):
 * {@code r = min(1, v / b)}. Індекс = 100 · середнє по джерелах (медіана r по сигналах джерела).
 */
@Service
public class HealthIndexService {

    /** Показник однієї сутності. */
    public record Health(String entityKey, double index, Map<String, Double> signals, Instant latest) {
    }

    private static final Duration FRESH_DEFAULT = Duration.ofHours(2);
    private static final Duration FRESH_RIPE = Duration.ofHours(12);
    private static final int CACHE_SIZE = 64;

    private final SignalStore store;
    private final NetPulseProperties props;
    private final Map<Instant, Map<String, Health>> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Instant, Map<String, Health>> e) {
                    return size() > CACHE_SIZE;
                }
            });

    public HealthIndexService(SignalStore store, NetPulseProperties props) {
        this.store = store;
        this.props = props;
    }

    /** Скидає кеш після нового збору. */
    public void invalidate() {
        cache.clear();
        nowCache = null;
    }

    /** Найдовше, скільки зберігається індекс «зараз» (на випадок даних, записаних в обхід конвеєра). */
    static final Duration NOW_TTL = Duration.ofMinutes(2);

    /** Індекс «зараз»: окремо від історичних моментів і з обмеженим часом життя. */
    private volatile NowEntry nowCache;

    private record NowEntry(Instant slot, Instant computedAt, Map<String, Health> value) {
    }

    /**
     * Обчислює індекс для всіх сутностей.
     *
     * @param at момент часу (null — зараз)
     * @return ключ сутності → показник
     */
    public Map<String, Health> compute(Instant at) {
        Duration grid = props.getGrid();
        Instant t = TimeSeriesAligner.floor(at == null ? Instant.now() : at, grid);
        if (at == null) {
            Instant latest = store.latestTs();
            if (latest != null && latest.isBefore(t)) {
                t = latest;
            }
        }
        if (at == null) {
            NowEntry n = nowCache;
            Instant now = Instant.now();
            if (n != null && n.slot().equals(t) && n.computedAt().isAfter(now.minus(NOW_TTL))) {
                return n.value();
            }
            Map<String, Health> result = doCompute(t, grid);
            nowCache = new NowEntry(t, now, result);
            return result;
        }
        Map<String, Health> cached = cache.get(t);
        if (cached != null) {
            return cached;
        }
        Map<String, Health> result = doCompute(t, grid);
        cache.put(t, result);
        return result;
    }

    private Map<String, Health> doCompute(Instant t, Duration grid) {
        // останні значення: слоти [t - 12h, t]
        Set<Instant> recentSlots = new HashSet<>();
        for (Instant s = t.minus(FRESH_RIPE); !s.isAfter(t); s = s.plus(grid)) {
            recentSlots.add(s);
        }
        Map<String, SignalPointRow> latest = new LinkedHashMap<>();
        for (SignalPointRow r : store.loadSlots(recentSlots)) {
            SignalType st = SignalType.byKey(r.signal()).orElse(null);
            if (st == null || !st.detectable()) {
                continue;
            }
            Duration fresh = st.source() == Source.RIPESTAT ? FRESH_RIPE : FRESH_DEFAULT;
            if (r.ts().isBefore(t.minus(fresh))) {
                continue;
            }
            latest.merge(r.entityKey() + "|" + r.signal(), r, (a, b) -> a.ts().isAfter(b.ts()) ? a : b);
        }
        // слоти для базового рівня
        Set<Instant> baseSlots = new HashSet<>();
        for (SignalPointRow r : latest.values()) {
            for (int d = 1; d <= 7; d++) {
                Instant c = r.ts().minus(Duration.ofDays(d));
                baseSlots.add(c.minus(grid));
                baseSlots.add(c);
                baseSlots.add(c.plus(grid));
            }
        }
        Map<String, List<Double>> base = new LinkedHashMap<>();
        Map<String, Instant> latestTs = new LinkedHashMap<>();
        latest.forEach((k, r) -> latestTs.put(k, r.ts()));
        for (SignalPointRow r : store.loadSlots(baseSlots)) {
            String k = r.entityKey() + "|" + r.signal();
            Instant lt = latestTs.get(k);
            if (lt == null) {
                continue;
            }
            long diffSec = Duration.between(r.ts(), lt).getSeconds();
            long phase = Math.floorMod(diffSec, 86400);
            if (phase <= grid.getSeconds() || phase >= 86400 - grid.getSeconds()) {
                SignalType st = SignalType.byKey(r.signal()).orElseThrow();
                base.computeIfAbsent(k, x -> new ArrayList<>()).add(st.healthValue(r.value()));
            }
        }
        Map<String, Map<Source, List<Double>>> perEntity = new TreeMap<>();
        Map<String, Map<String, Double>> perSignal = new TreeMap<>();
        Map<String, Instant> entityLatest = new TreeMap<>();
        for (Map.Entry<String, SignalPointRow> e : latest.entrySet()) {
            SignalPointRow r = e.getValue();
            SignalType st = SignalType.byKey(r.signal()).orElseThrow();
            List<Double> b = base.get(e.getKey());
            if (b == null || b.size() < 3) {
                continue;
            }
            double med = SeasonalBaseline.Stats.median(b.stream().mapToDouble(Double::doubleValue).toArray(), b.size());
            double h = st.healthValue(r.value());
            if (Double.isNaN(h) || Double.isNaN(med) || med <= 0) {
                continue;
            }
            double ratio = Math.max(0, Math.min(1, h / med));
            perEntity.computeIfAbsent(r.entityKey(), x -> new EnumMap<>(Source.class))
                    .computeIfAbsent(st.source(), x -> new ArrayList<>()).add(ratio);
            perSignal.computeIfAbsent(r.entityKey(), x -> new TreeMap<>()).put(r.signal(), Math.round(ratio * 1000) / 1000.0);
            entityLatest.merge(r.entityKey(), r.ts(), (a, c) -> a.isAfter(c) ? a : c);
        }
        Map<String, Health> out = new LinkedHashMap<>();
        perEntity.forEach((key, bySource) -> {
            double idx = bySource.values().stream().mapToDouble(l -> SeasonalBaseline.Stats.median(
                    l.stream().mapToDouble(Double::doubleValue).toArray(), l.size())).average().orElse(Double.NaN);
            out.put(key, new Health(key, Math.round(idx * 1000) / 10.0, perSignal.get(key), entityLatest.get(key)));
        });
        return out;
    }
}
