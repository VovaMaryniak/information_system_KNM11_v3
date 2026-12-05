package ua.knm.netpulse.detection;

import ua.knm.netpulse.normalizer.SeasonalBaseline;

import java.util.Arrays;
import java.util.List;

/**
 * Метод 4. Декомпозиція STL (Seasonal-Trend decomposition, Cleveland et al., 1990) у
 * спрощеному робастному варіанті: замість LOESS використано ковзні медіани/середні.
 * <pre>
 * повторити n_inner разів:
 *   D = Y − T                                  (детрендування)
 *   C = ковзна медіана по циклічних підрядах D  (n_s циклів)
 *   L = MA_3(MA_P(MA_P(C)))                     (низькочастотний фільтр)
 *   S = C − L                                  (сезонна складова)
 *   T = ковзна медіана (Y − S), вікно P          (тренд)
 * R = Y − T − S                                (залишок)
 * </pre>
 * Аномалія: {@code R_t < −z·1.4826·MAD(R)} і {@code Y_t < (1 − minDrop)(T_t + S_t)}.
 */
public class StlDetector implements AnomalyDetector {

    private final int period;
    private final int seasonalCycles;
    private final int innerLoops;
    private final double z;
    private final double minDrop;
    private final IntervalExtractor extractor;

    /**
     * @param period         довжина сезону в слотах (144 = доба при кроці 10 хв)
     * @param seasonalCycles кількість циклів у вікні згладжування сезонних підрядів
     * @param z              поріг для залишку в одиницях робастного σ
     * @param minDrop        мінімальне відносне падіння
     * @param extractor      правила побудови інтервалів
     */
    public StlDetector(int period, int seasonalCycles, double z, double minDrop, IntervalExtractor extractor) {
        this.period = period;
        this.seasonalCycles = seasonalCycles;
        this.innerLoops = 2;
        this.z = z;
        this.minDrop = minDrop;
        this.extractor = extractor;
    }

    @Override
    public String id() {
        return "stl";
    }

    @Override
    public String label() {
        return "STL-декомпозиція (залишок)";
    }

    /** Результат декомпозиції. */
    public record Decomposition(double[] trend, double[] seasonal, double[] residual) {
    }

    /**
     * Розкладає ряд на тренд, сезонну складову і залишок.
     *
     * @param y ряд (пропуски заповнюються лінійною інтерполяцією)
     * @return компоненти
     */
    public Decomposition decompose(double[] y) {
        int n = y.length;
        double[] filled = interpolate(y);
        double[] trend = new double[n];
        double[] seasonal = new double[n];
        for (int it = 0; it < innerLoops; it++) {
            double[] d = new double[n];
            for (int i = 0; i < n; i++) {
                d[i] = filled[i] - trend[i];
            }
            double[] c = cycleSubseriesMedian(d);
            double[] l = movingAverage(movingAverage(movingAverage(c, period), period), 3);
            for (int i = 0; i < n; i++) {
                seasonal[i] = c[i] - l[i];
            }
            double[] ds = new double[n];
            for (int i = 0; i < n; i++) {
                ds[i] = filled[i] - seasonal[i];
            }
            trend = movingMedian(ds, period + 1);
        }
        double[] r = new double[n];
        for (int i = 0; i < n; i++) {
            r[i] = Double.isNaN(y[i]) ? Double.NaN : y[i] - trend[i] - seasonal[i];
        }
        return new Decomposition(trend, seasonal, r);
    }

    @Override
    public List<Anomaly> detect(double[] y, int evalFrom) {
        int n = y.length;
        boolean[] flags = new boolean[n];
        double[] expected = new double[n];
        double[] score = new double[n];
        if (Arrays.stream(y).filter(x -> !Double.isNaN(x)).count() < 2L * period) {
            return List.of();
        }
        Decomposition d = decompose(y);
        double madR = mad(d.residual());
        double sigma = Math.max(1.4826 * madR, 1e-9);
        for (int i = 0; i < n; i++) {
            expected[i] = d.trend()[i] + d.seasonal()[i];
            if (Double.isNaN(y[i])) {
                score[i] = Double.NaN;
                continue;
            }
            double zi = d.residual()[i] / Math.max(sigma, 0.01 * Math.abs(expected[i]));
            score[i] = zi;
            flags[i] = zi < -z && y[i] < (1 - minDrop) * expected[i];
        }
        return extractor.extract(flags, y, expected, score, evalFrom);
    }

    private double[] cycleSubseriesMedian(double[] d) {
        int n = d.length;
        double[] out = new double[n];
        int half = seasonalCycles / 2;
        double[] buf = new double[seasonalCycles + 1];
        for (int i = 0; i < n; i++) {
            int m = 0;
            for (int k = -half; k <= half; k++) {
                int j = i + k * period;
                if (j >= 0 && j < n) {
                    buf[m++] = d[j];
                }
            }
            out[i] = SeasonalBaseline.Stats.median(buf, m);
        }
        return out;
    }

    static double[] movingAverage(double[] x, int w) {
        int n = x.length;
        double[] out = new double[n];
        double[] prefix = new double[n + 1];
        for (int i = 0; i < n; i++) {
            prefix[i + 1] = prefix[i] + x[i];
        }
        int half = w / 2;
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - half);
            int b = Math.min(n, i - half + w);
            if (b <= a) {
                b = Math.min(n, a + 1);
            }
            out[i] = (prefix[b] - prefix[a]) / (b - a);
        }
        return out;
    }

    static double[] movingMedian(double[] x, int w) {
        int n = x.length;
        double[] out = new double[n];
        int half = w / 2;
        double[] buf = new double[w];
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - half);
            int b = Math.min(n, i + half + 1);
            System.arraycopy(x, a, buf, 0, b - a);
            out[i] = SeasonalBaseline.Stats.median(buf, b - a);
        }
        return out;
    }

    static double[] interpolate(double[] y) {
        int n = y.length;
        double[] out = Arrays.copyOf(y, n);
        int last = -1;
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(out[i])) {
                continue;
            }
            if (last == -1) {
                for (int k = 0; k < i; k++) {
                    out[k] = out[i];
                }
            } else if (i - last > 1) {
                for (int k = last + 1; k < i; k++) {
                    out[k] = out[last] + (out[i] - out[last]) * (k - last) / (i - last);
                }
            }
            last = i;
        }
        if (last == -1) {
            Arrays.fill(out, 0);
        } else {
            for (int k = last + 1; k < n; k++) {
                out[k] = out[last];
            }
        }
        return out;
    }

    private static double mad(double[] r) {
        double med = SeasonalBaseline.Stats.nanMedian(r);
        double[] dev = Arrays.stream(r).filter(x -> !Double.isNaN(x)).map(x -> Math.abs(x - med)).toArray();
        return SeasonalBaseline.Stats.median(dev, dev.length);
    }
}
