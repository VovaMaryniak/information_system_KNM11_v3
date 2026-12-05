package ua.knm.netpulse.detection;

import ua.knm.netpulse.normalizer.SeasonalBaseline;

import java.util.List;

/**
 * Метод 3. Односторонній CUSUM на відносному дефіциті {@code x_t = 1 − v_t / b_t}:
 * {@code S_t = max(0, S_{t−1} + x_t − δ)}; тривога при {@code S_t > h}. Початок події —
 * останній момент, коли {@code S} був нульовим (оцінка моменту зміни), кінець — перший
 * «нормальний» слот ({@code x_t < δ}), після чого сума скидається.
 */
public class CusumDetector implements AnomalyDetector {

    private final double drift;
    private final double h;
    private final SeasonalBaseline baseline;
    private final IntervalExtractor extractor;

    /**
     * @param drift     допустимий дрейф δ (частка, 0.05 = 5%)
     * @param h         поріг тривоги
     * @param days      глибина історії, днів
     * @param extractor правила побудови інтервалів
     */
    public CusumDetector(double drift, double h, int days, IntervalExtractor extractor) {
        this.drift = drift;
        this.h = h;
        this.baseline = new SeasonalBaseline(144, days, 1);
        this.extractor = extractor;
    }

    @Override
    public String id() {
        return "cusum";
    }

    @Override
    public String label() {
        return "CUSUM (накопичений дефіцит)";
    }

    @Override
    public List<Anomaly> detect(double[] v, int evalFrom) {
        double[] b = baseline.median(v);
        boolean[] flags = new boolean[v.length];
        double[] score = new double[v.length];
        double s = 0;
        int onset = -1;
        boolean alarm = false;
        for (int i = 0; i < v.length; i++) {
            if (Double.isNaN(v[i]) || Double.isNaN(b[i]) || b[i] <= 0) {
                score[i] = Double.NaN;
                if (alarm) {
                    flags[i] = true;
                }
                continue;
            }
            double x = 1 - v[i] / b[i];
            if (x < drift) {
                s = 0;
                onset = -1;
                alarm = false;
                score[i] = 0;
                continue;
            }
            if (s == 0) {
                onset = i;
            }
            s += x - drift;
            score[i] = s;
            if (s > h) {
                if (!alarm) {
                    for (int k = Math.max(0, onset); k < i; k++) {
                        flags[k] = true;
                    }
                }
                alarm = true;
                flags[i] = true;
            }
        }
        return extractor.extract(flags, v, b, score, evalFrom);
    }
}
