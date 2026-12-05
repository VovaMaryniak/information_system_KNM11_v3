package ua.knm.netpulse.detection;

import ua.knm.netpulse.normalizer.SeasonalBaseline;

import java.util.List;

/**
 * Метод 2. Робастний z-score з урахуванням добової сезонності:
 * {@code z_t = (v_t − med_t) / (1.4826 · MAD_t)}, де медіана і MAD рахуються за значеннями
 * того самого часу доби за попередні дні. Аномалія, якщо {@code z_t < −z*} і падіння
 * перевищує мінімальну відносну величину (захист від MAD ≈ 0 у стабільних рядах).
 */
public class RobustZScoreDetector implements AnomalyDetector {

    private final double zThreshold;
    private final double minDrop;
    private final SeasonalBaseline baseline;
    private final IntervalExtractor extractor;

    /**
     * @param zThreshold поріг z
     * @param minDrop    мінімальне відносне падіння (0.05 = 5%)
     * @param days       глибина історії, днів
     * @param extractor  правила побудови інтервалів
     */
    public RobustZScoreDetector(double zThreshold, double minDrop, int days, IntervalExtractor extractor) {
        this.zThreshold = zThreshold;
        this.minDrop = minDrop;
        this.baseline = new SeasonalBaseline(144, days, 1);
        this.extractor = extractor;
    }

    @Override
    public String id() {
        return "robust-z";
    }

    @Override
    public String label() {
        return "Робастний z-score (медіана + MAD, сезонний)";
    }

    @Override
    public List<Anomaly> detect(double[] v, int evalFrom) {
        double[] med = baseline.median(v);
        double[] mad = baseline.mad(v);
        boolean[] flags = new boolean[v.length];
        double[] z = new double[v.length];
        for (int i = 0; i < v.length; i++) {
            if (Double.isNaN(v[i]) || Double.isNaN(med[i]) || med[i] <= 0) {
                z[i] = Double.NaN;
                continue;
            }
            double sigma = Math.max(1.4826 * mad[i], 0.01 * Math.abs(med[i]));
            z[i] = (v[i] - med[i]) / sigma;
            flags[i] = z[i] < -zThreshold && v[i] < (1 - minDrop) * med[i];
        }
        return extractor.extract(flags, v, med, z, evalFrom);
    }
}
