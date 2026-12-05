package ua.knm.netpulse.normalizer;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class SeasonalBaselineTest {

    @Test
    void baselineIsMedianOfSameTimeOfDay() {
        SeasonalBaseline b = new SeasonalBaseline(4, 3, 0);
        double[] v = {1, 2, 3, 4, 5, 6, 7, 8, 100, 10, 11, 12, 0, 0, 0, 0};
        double[] m = b.median(v);
        assertThat(m[12]).isEqualTo(5); // median(1, 5, 100)
        assertThat(m[3]).isNaN();       // немає історії
    }

    @Test
    void madIsRobust() {
        SeasonalBaseline b = new SeasonalBaseline(1, 5, 0);
        double[] v = {10, 10, 11, 9, 1000, 10};
        assertThat(b.mad(v)[5]).isEqualTo(1);
    }

    @Test
    void normalizeDividesByBaseline() {
        double[] n = SeasonalBaseline.normalize(new double[]{5, Double.NaN, 3}, new double[]{10, 1, 0});
        assertThat(n[0]).isEqualTo(0.5);
        assertThat(n[1]).isNaN();
        assertThat(n[2]).isNaN();
    }

    @Test
    void standardBaselineUsesDailyPeriod() {
        double[] v = new double[144 * 8];
        Arrays.fill(v, 42);
        SeasonalBaseline b = SeasonalBaseline.standard();
        assertThat(b.period()).isEqualTo(144);
        assertThat(b.median(v)[144 * 7 + 5]).isEqualTo(42);
    }

    @Test
    void statsMedian() {
        assertThat(SeasonalBaseline.Stats.median(new double[]{3, 1, 2, 4}, 4)).isEqualTo(2.5);
        assertThat(SeasonalBaseline.Stats.median(new double[0], 0)).isNaN();
        assertThat(SeasonalBaseline.Stats.nanMedian(new double[]{Double.NaN, 1, 3})).isEqualTo(2);
    }
}
