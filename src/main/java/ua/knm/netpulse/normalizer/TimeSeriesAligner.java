package ua.knm.netpulse.normalizer;

import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.repository.SignalPointRow;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Вирівнювання часових рядів різної гранулярності на єдину сітку (за замовчуванням 10 хв, UTC).
 * <ul>
 *   <li>дрібніший за сітку крок (BGP 5 хв, Atlas 4 хв) — агрегація в слоті (середнє/останнє/сума);</li>
 *   <li>крупніший крок (GTR 30 хв, RIPEstat 1–8 год) — значення поширюється на всі слоти
 *       свого інтервалу (для сум — рівномірно ділиться), такі слоти позначаються як {@code filled};</li>
 *   <li>короткі пропуски (до {@code maxGapSlots}) заповнюються лінійною інтерполяцією.</li>
 * </ul>
 */
public final class TimeSeriesAligner {

    private final Duration grid;
    private final int maxGapSlots;

    /**
     * @param grid        крок сітки
     * @param maxGapSlots максимальна довжина пропуску (у слотах) для інтерполяції
     */
    public TimeSeriesAligner(Duration grid, int maxGapSlots) {
        this.grid = grid;
        this.maxGapSlots = maxGapSlots;
    }

    /** @return крок сітки */
    public Duration grid() {
        return grid;
    }

    /**
     * Округлення часу вниз до початку слоту.
     *
     * @param t    час
     * @param grid крок
     * @return початок слоту
     */
    public static Instant floor(Instant t, Duration grid) {
        long g = grid.getSeconds();
        return Instant.ofEpochSecond(Math.floorDiv(t.getEpochSecond(), g) * g);
    }

    /**
     * Вирівнює спостереження одного ряду (одна сутність, один сигнал).
     *
     * @param obs    сирі спостереження
     * @param type   тип сигналу (визначає агрегацію)
     * @param source джерело
     * @return точки сітки, впорядковані за часом
     */
    public List<SignalPointRow> align(List<RawObservation> obs, SignalType type, Source source) {
        if (obs.isEmpty()) {
            return List.of();
        }
        String entity = obs.get(0).entityKey();
        long g = grid.getSeconds();
        TreeMap<Long, double[]> acc = new TreeMap<>(); // slot -> [sum, count, last, lastTs, filledFlag]
        List<RawObservation> sorted = new ArrayList<>(obs);
        sorted.sort(Comparator.comparing(RawObservation::ts));
        for (RawObservation o : sorted) {
            long slot = Math.floorDiv(o.ts().getEpochSecond(), g) * g;
            int span = o.stepSeconds() > g ? (int) Math.max(1, o.stepSeconds() / g) : 1;
            double v = type.aggregation() == SignalType.Aggregation.SUM && span > 1 ? o.value() / span : o.value();
            for (int k = 0; k < span; k++) {
                long s = slot + k * g;
                double[] a = acc.computeIfAbsent(s, x -> new double[]{0, 0, Double.NaN, Double.NEGATIVE_INFINITY, 1});
                a[0] += v;
                a[1] += 1;
                a[2] = v;
                if (k == 0) {
                    a[4] = 0; // хоча б одне пряме спостереження
                }
            }
        }
        List<SignalPointRow> out = new ArrayList<>();
        Long prevSlot = null;
        double prevVal = Double.NaN;
        for (Map.Entry<Long, double[]> e : acc.entrySet()) {
            double[] a = e.getValue();
            double val = switch (type.aggregation()) {
                case MEAN -> a[0] / a[1];
                case LAST -> a[2];
                case SUM -> a[0];
            };
            long slot = e.getKey();
            if (prevSlot != null) {
                long gapSlots = (slot - prevSlot) / g - 1;
                if (gapSlots > 0 && gapSlots <= maxGapSlots) {
                    for (int k = 1; k <= gapSlots; k++) {
                        double interp = prevVal + (val - prevVal) * k / (gapSlots + 1);
                        out.add(new SignalPointRow(entity, type.key(), Instant.ofEpochSecond(prevSlot + k * g), source, interp, true));
                    }
                }
            }
            out.add(new SignalPointRow(entity, type.key(), Instant.ofEpochSecond(slot), source, val, a[4] > 0));
            prevSlot = slot;
            prevVal = val;
        }
        return out;
    }

    /**
     * Перетворює точки на щільний масив сітки [from, to) з NaN для пропусків.
     *
     * @param rows точки
     * @param from початок (вирівнюється вниз)
     * @param to   кінець
     * @return масив значень
     */
    public double[] toArray(List<SignalPointRow> rows, Instant from, Instant to) {
        long g = grid.getSeconds();
        long start = floor(from, grid).getEpochSecond();
        int n = (int) Math.max(0, (to.getEpochSecond() - start + g - 1) / g);
        double[] v = new double[n];
        Arrays.fill(v, Double.NaN);
        for (SignalPointRow r : rows) {
            long idx = (r.ts().getEpochSecond() - start) / g;
            if (idx >= 0 && idx < n) {
                v[(int) idx] = r.value();
            }
        }
        return v;
    }
}
