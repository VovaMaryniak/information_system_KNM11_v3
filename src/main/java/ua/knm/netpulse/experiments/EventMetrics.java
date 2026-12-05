package ua.knm.netpulse.experiments;

import ua.knm.netpulse.fusion.IntervalMath;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Оцінювання на рівні подій. Передбачена подія p зіставляється з еталонною g, якщо вони
 * стосуються однієї сутності, а інтервали перетинаються з допуском ±tolerance.
 * <ul>
 *   <li>Precision = |{p : ∃g, match(p,g)}| / |P|;</li>
 *   <li>Recall = |{g : ∃p, match(p,g)}| / |G|;</li>
 *   <li>F1 = 2PR / (P + R);</li>
 *   <li>затримка = max(start(p) − start(g), −tolerance) для найранішого p, зіставленого з g (медіана, хв).
 *       Обмеження знизу: тривала деградація, що почалася задовго до g, не є «раннім виявленням» g;</li>
 *   <li>IoU = |p ∩ g| / |p ∪ g| для найкращої пари (середнє);</li>
 *   <li>хибні тривоги на тиждень = (|P| − TP) / тижні періоду.</li>
 * </ul>
 */
public final class EventMetrics {

    private final Duration tolerance;

    public EventMetrics(Duration tolerance) {
        this.tolerance = tolerance;
    }

    /**
     * @param predicted передбачені події
     * @param truth     еталон
     * @param from      початок періоду оцінювання
     * @param to        кінець періоду
     * @return метрики
     */
    public MetricsResult evaluate(Collection<Interval> predicted, Collection<Interval> truth, Instant from, Instant to) {
        return evaluate(predicted, truth, from, to, Set.of());
    }

    /**
     * Варіант, у якому передбачення з множини {@code ignore} (наприклад, реальні події
     * в синтетичному тесті) не вважаються ні TP, ні хибними тривогами.
     *
     * @return метрики
     */
    public MetricsResult evaluate(Collection<Interval> predicted, Collection<Interval> truth, Instant from, Instant to,
                                  Collection<Interval> ignore) {
        List<Interval> p = predicted.stream().filter(x -> inPeriod(x, from, to)).toList();
        List<Interval> g = truth.stream().filter(x -> inPeriod(x, from, to)).toList();
        int tp = 0;
        int ignored = 0;
        for (Interval x : p) {
            if (g.stream().anyMatch(y -> match(x, y))) {
                tp++;
            } else if (ignore.stream().anyMatch(y -> match(x, y))) {
                ignored++;
            }
        }
        int detected = 0;
        List<Double> delays = new ArrayList<>();
        List<Double> ious = new ArrayList<>();
        for (Interval y : g) {
            List<Interval> m = p.stream().filter(x -> match(x, y)).toList();
            if (m.isEmpty()) {
                continue;
            }
            detected++;
            Instant first = m.stream().map(Interval::start).min(Instant::compareTo).orElseThrow();
            double delay = Duration.between(y.start(), first).toMinutes();
            delays.add(Math.max(delay, -tolerance.toMinutes()));
            ious.add(m.stream().mapToDouble(x -> IntervalMath.iou(x.start(), x.end(), y.start(), y.end())).max().orElse(0));
        }
        int n = p.size() - ignored;
        double precision = n == 0 ? 0 : (double) tp / n;
        double recall = g.isEmpty() ? 0 : (double) detected / g.size();
        double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);
        double weeks = Math.max(1e-9, Duration.between(from, to).toHours() / (24.0 * 7));
        return new MetricsResult(n, g.size(), tp, detected, precision, recall, f1, median(delays),
                ious.stream().mapToDouble(Double::doubleValue).average().orElse(0), (n - tp) / weeks);
    }

    /** @return true, якщо p і g стосуються однієї сутності й перетинаються з допуском */
    public boolean match(Interval p, Interval g) {
        return p.entity().equals(g.entity()) && IntervalMath.overlaps(p.start(), p.end(), g.start(), g.end(), tolerance);
    }

    private static boolean inPeriod(Interval x, Instant from, Instant to) {
        return !x.start().isBefore(from) && x.start().isBefore(to);
    }

    static double median(List<Double> v) {
        if (v.isEmpty()) {
            return Double.NaN;
        }
        List<Double> s = new ArrayList<>(v);
        s.sort(Double::compareTo);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }
}
