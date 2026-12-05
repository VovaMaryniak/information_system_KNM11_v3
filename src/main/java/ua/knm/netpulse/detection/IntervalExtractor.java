package ua.knm.netpulse.detection;

import java.util.ArrayList;
import java.util.List;

/**
 * Перетворює помітки аномальних слотів на інтервали: зливає інтервали, розділені
 * короткими розривами, відкидає занадто короткі й мілкі.
 */
public final class IntervalExtractor {

    private final int minLength;
    private final int maxGap;
    private final double minDepth;

    /**
     * @param minLength мінімальна тривалість (слотів)
     * @param maxGap    максимальний розрив, що зливається (слотів)
     * @param minDepth  мінімальна глибина падіння
     */
    public IntervalExtractor(int minLength, int maxGap, double minDepth) {
        this.minLength = minLength;
        this.maxGap = maxGap;
        this.minDepth = minDepth;
    }

    /** @return параметри за замовчуванням: ≥ 2 слоти (20 хв), розрив ≤ 1 слот, глибина ≥ 5% */
    public static IntervalExtractor defaults() {
        return new IntervalExtractor(2, 1, 0.05);
    }

    /**
     * @param flags    помітки аномальних слотів
     * @param values   значення
     * @param expected очікувані значення
     * @param score    оцінка детектора в кожному слоті (для підсумку інтервалу береться екстремум за модулем)
     * @param evalFrom мінімальний кінець інтервалу
     * @return інтервали
     */
    public List<Anomaly> extract(boolean[] flags, double[] values, double[] expected, double[] score, int evalFrom) {
        List<int[]> raw = new ArrayList<>();
        int i = 0;
        while (i < flags.length) {
            if (!flags[i]) {
                i++;
                continue;
            }
            int s = i;
            while (i < flags.length && flags[i]) {
                i++;
            }
            if (!raw.isEmpty() && s - raw.get(raw.size() - 1)[1] <= maxGap) {
                raw.get(raw.size() - 1)[1] = i;
            } else {
                raw.add(new int[]{s, i});
            }
        }
        List<Anomaly> out = new ArrayList<>();
        for (int[] r : raw) {
            if (r[1] - r[0] < minLength || r[1] <= evalFrom) {
                continue;
            }
            double minRatio = Double.POSITIVE_INFINITY;
            double minVal = Double.NaN;
            double exp = Double.NaN;
            double sc = 0;
            for (int k = r[0]; k < r[1]; k++) {
                if (score != null && !Double.isNaN(score[k]) && Math.abs(score[k]) > Math.abs(sc)) {
                    sc = score[k];
                }
                if (Double.isNaN(values[k]) || Double.isNaN(expected[k]) || expected[k] <= 0) {
                    continue;
                }
                double ratio = values[k] / expected[k];
                if (ratio < minRatio) {
                    minRatio = ratio;
                    minVal = values[k];
                    exp = expected[k];
                }
            }
            double depth = Double.isInfinite(minRatio) ? 0 : Math.max(0, Math.min(1, 1 - minRatio));
            if (depth >= minDepth) {
                out.add(new Anomaly(r[0], r[1], depth, minVal, exp, sc));
            }
        }
        return out;
    }
}
