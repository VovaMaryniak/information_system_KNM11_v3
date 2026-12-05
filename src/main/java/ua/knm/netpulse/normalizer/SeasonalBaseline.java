package ua.knm.netpulse.normalizer;

import java.util.Arrays;

/**
 * «Звичайний» рівень сигналу: медіана значень за попередні {@code days} днів у той самий
 * час доби (±{@code halfWidth} слотів). Використовується для нормалізації
 * ({@code v / baseline}) і як основа детекторів.
 */
public final class SeasonalBaseline {

    private final int period;
    private final int days;
    private final int halfWidth;
    private final int minSamples;

    /**
     * @param period    кількість слотів у добі (144 для 10 хв)
     * @param days      кількість попередніх днів
     * @param halfWidth півширина вікна навколо того самого часу доби
     */
    public SeasonalBaseline(int period, int days, int halfWidth) {
        this.period = period;
        this.days = days;
        this.halfWidth = halfWidth;
        this.minSamples = Math.max(3, days);
    }

    /** @return базовий рівень для стандартної сітки 10 хв, 7 днів, ±1 слот */
    public static SeasonalBaseline standard() {
        return new SeasonalBaseline(144, 7, 1);
    }

    /** @return кількість слотів у сезонному періоді */
    public int period() {
        return period;
    }

    /**
     * Обчислює базовий рівень для кожної точки ряду.
     *
     * @param v ряд (NaN — пропуск)
     * @return медіани (NaN, якщо історії замало)
     */
    public double[] median(double[] v) {
        double[] out = new double[v.length];
        double[] buf = new double[days * (2 * halfWidth + 1)];
        for (int i = 0; i < v.length; i++) {
            int n = collect(v, i, buf);
            out[i] = n >= minSamples ? Stats.median(buf, n) : Double.NaN;
        }
        return out;
    }

    /**
     * Робастний розкид: MAD значень того самого часу доби за попередні дні.
     *
     * @param v ряд
     * @return MAD (NaN, якщо історії замало)
     */
    public double[] mad(double[] v) {
        double[] out = new double[v.length];
        double[] buf = new double[days * (2 * halfWidth + 1)];
        for (int i = 0; i < v.length; i++) {
            int n = collect(v, i, buf);
            if (n < minSamples) {
                out[i] = Double.NaN;
                continue;
            }
            double med = Stats.median(buf, n);
            double[] dev = new double[n];
            for (int k = 0; k < n; k++) {
                dev[k] = Math.abs(buf[k] - med);
            }
            out[i] = Stats.median(dev, n);
        }
        return out;
    }

    private int collect(double[] v, int i, double[] buf) {
        int n = 0;
        for (int d = 1; d <= days; d++) {
            int c = i - d * period;
            for (int w = -halfWidth; w <= halfWidth; w++) {
                int j = c + w;
                if (j >= 0 && j < v.length && !Double.isNaN(v[j])) {
                    buf[n++] = v[j];
                }
            }
        }
        return n;
    }

    /**
     * Нормалізує ряд відносно базового рівня.
     *
     * @param v        ряд
     * @param baseline базовий рівень
     * @return {@code v / baseline} (NaN, якщо базовий рівень невідомий або нульовий)
     */
    public static double[] normalize(double[] v, double[] baseline) {
        double[] out = new double[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = Double.isNaN(v[i]) || Double.isNaN(baseline[i]) || baseline[i] == 0 ? Double.NaN : v[i] / baseline[i];
        }
        return out;
    }

    /** Допоміжна статистика без зайвих алокацій. */
    public static final class Stats {
        private Stats() {
        }

        /**
         * Медіана перших n елементів (масив копіюється).
         *
         * @param a масив
         * @param n кількість елементів
         * @return медіана
         */
        public static double median(double[] a, int n) {
            if (n == 0) {
                return Double.NaN;
            }
            double[] c = Arrays.copyOf(a, n);
            Arrays.sort(c);
            return n % 2 == 1 ? c[n / 2] : (c[n / 2 - 1] + c[n / 2]) / 2.0;
        }

        /**
         * Медіана без NaN.
         *
         * @param a масив
         * @return медіана
         */
        public static double nanMedian(double[] a) {
            double[] c = Arrays.stream(a).filter(x -> !Double.isNaN(x)).toArray();
            return median(c, c.length);
        }
    }
}
