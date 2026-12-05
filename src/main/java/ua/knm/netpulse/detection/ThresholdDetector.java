package ua.knm.netpulse.detection;

import ua.knm.netpulse.normalizer.SeasonalBaseline;

import java.util.List;

/**
 * Метод 1. Рухомий поріг: аномалія, якщо {@code v_t < k · b_t}, де {@code b_t} — медіана
 * значень за попередні {@code days} днів у той самий час доби.
 */
public class ThresholdDetector implements AnomalyDetector {

    private final double k;
    private final SeasonalBaseline baseline;
    private final IntervalExtractor extractor;

    /**
     * @param k         частка базового рівня (0.8 → падіння на 20%)
     * @param days      глибина вікна базового рівня, днів
     * @param extractor правила побудови інтервалів
     */
    public ThresholdDetector(double k, int days, IntervalExtractor extractor) {
        this.k = k;
        this.baseline = new SeasonalBaseline(144, days, 1);
        this.extractor = extractor;
    }

    @Override
    public String id() {
        return "threshold";
    }

    @Override
    public String label() {
        return "Рухомий поріг (k·медіана)";
    }

    @Override
    public List<Anomaly> detect(double[] v, int evalFrom) {
        double[] b = baseline.median(v);
        boolean[] flags = new boolean[v.length];
        double[] score = new double[v.length];
        for (int i = 0; i < v.length; i++) {
            if (Double.isNaN(v[i]) || Double.isNaN(b[i]) || b[i] <= 0) {
                score[i] = Double.NaN;
                continue;
            }
            score[i] = v[i] / b[i];
            flags[i] = v[i] < k * b[i];
        }
        return extractor.extract(flags, v, b, score, evalFrom);
    }
}
