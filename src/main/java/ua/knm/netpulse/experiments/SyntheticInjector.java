package ua.knm.netpulse.experiments;

import ua.knm.netpulse.detection.SeriesView;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.fusion.IntervalMath;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * Вбудовування штучних падінь у реальні «спокійні» ряди (фіксований seed).
 * Для обраної сутності падіння одночасно вноситься в усі її сигнали (як реальний збій,
 * що його бачать усі джерела) з індивідуальним множником глибини 0.7–1.0.
 * Глибина ~ U(0.1, 0.9), тривалість ~ лог-рівномірна 10 хв – 6 год.
 */
public final class SyntheticInjector {

    /** Результат: модифіковані ряди та вбудовані інтервали з їхніми параметрами. */
    public record Result(Map<String, SeriesView> series, List<Interval> injected, Map<Interval, double[]> params) {
    }

    private final long seed;
    private final int perEntity;

    public SyntheticInjector(long seed, int perEntity) {
        this.seed = seed;
        this.perEntity = perEntity;
    }

    /**
     * @param original ряди знімка
     * @param evalFrom початок періоду, куди можна вбудовувати
     * @param avoid    реальні події (уникаються ±6 год), щоб ряд був «спокійним»
     * @return модифіковані ряди
     */
    public Result inject(Map<String, SeriesView> original, Instant evalFrom, Collection<Interval> avoid) {
        Random rnd = new Random(seed);
        Map<String, SeriesView> out = new LinkedHashMap<>();
        original.forEach((k, v) -> out.put(k, new SeriesView(v.entityKey(), v.signal(), v.start(), v.step(),
                Arrays.copyOf(v.raw(), v.raw().length))));
        Map<String, List<SeriesView>> byEntity = out.values().stream().filter(s -> s.signal().detectable())
                .collect(Collectors.groupingBy(SeriesView::entityKey, LinkedHashMap::new, Collectors.toList()));
        List<Interval> injected = new ArrayList<>();
        Map<Interval, double[]> params = new LinkedHashMap<>();
        Duration pad = Duration.ofHours(6);
        for (Map.Entry<String, List<SeriesView>> e : byEntity.entrySet()) {
            SeriesView ref = e.getValue().get(0);
            int n = ref.raw().length;
            int from = Math.max(0, ref.indexOf(evalFrom));
            int maxSlots = 36;
            if (n - from - maxSlots <= 0) {
                continue;
            }
            List<Interval> mine = new ArrayList<>();
            for (int attempt = 0; attempt < 300 && mine.size() < perEntity; attempt++) {
                double depth = 0.1 + 0.8 * rnd.nextDouble();
                double minutes = Math.exp(Math.log(10) + rnd.nextDouble() * (Math.log(360) - Math.log(10)));
                int slots = Math.max(1, (int) Math.round(minutes / ref.step().toMinutes()));
                int idx = from + rnd.nextInt(n - from - maxSlots);
                Instant s = ref.timeAt(idx);
                Instant en = ref.timeAt(idx + slots);
                boolean clash = avoid.stream().anyMatch(a -> a.entity().equals(e.getKey())
                        && IntervalMath.overlaps(a.start(), a.end(), s, en, pad))
                        || mine.stream().anyMatch(a -> IntervalMath.overlaps(a.start(), a.end(), s, en, Duration.ofDays(1)));
                boolean hasData = e.getValue().stream().anyMatch(sv -> !Double.isNaN(sv.raw()[idx]));
                if (clash || !hasData) {
                    continue;
                }
                Interval iv = new Interval(e.getKey(), s, en, "synthetic", String.format(java.util.Locale.ROOT, "depth=%.2f", depth));
                mine.add(iv);
                params.put(iv, new double[]{depth, slots * ref.step().toMinutes()});
                for (SeriesView sv : e.getValue()) {
                    double d = depth * (0.7 + 0.3 * rnd.nextDouble());
                    for (int k = idx; k < idx + slots && k < n; k++) {
                        sv.raw()[k] = apply(sv.signal(), sv.raw()[k], d);
                    }
                }
            }
            injected.addAll(mine);
        }
        return new Result(out, injected, params);
    }

    /**
     * Застосовує падіння «здоров'я» сигналу на глибину d до сирого значення.
     *
     * @return модифіковане значення
     */
    static double apply(SignalType st, double raw, double d) {
        if (Double.isNaN(raw)) {
            return raw;
        }
        return switch (st) {
            case ATLAS_LOSS -> 100 - (100 - raw) * (1 - d);
            case ATLAS_RTT -> raw / Math.max(1e-6, 1 - d);
            default -> raw * (1 - d);
        };
    }
}
