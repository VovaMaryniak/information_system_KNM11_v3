package ua.knm.netpulse.detection;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IntervalExtractorTest {

    @Test
    void mergesShortGapsAndDropsShortIntervals() {
        boolean[] f = new boolean[20];
        f[2] = f[3] = true;          // 2 слоти
        f[5] = f[6] = true;          // розрив 1 → злиття з попереднім
        f[12] = true;                // 1 слот → відкидається
        double[] v = new double[20];
        Arrays.fill(v, 50);
        double[] e = new double[20];
        Arrays.fill(e, 100);
        v[3] = 20;
        List<Anomaly> a = new IntervalExtractor(2, 1, 0.05).extract(f, v, e, null, 0);
        assertThat(a).hasSize(1);
        assertThat(a.get(0).start()).isEqualTo(2);
        assertThat(a.get(0).end()).isEqualTo(7);
        assertThat(a.get(0).depth()).isEqualTo(0.8);
        assertThat(a.get(0).length()).isEqualTo(5);
        assertThat(a.get(0).minValue()).isEqualTo(20);
    }

    @Test
    void dropsShallowIntervals() {
        boolean[] f = {true, true, true};
        double[] v = {98, 97, 99};
        double[] e = {100, 100, 100};
        assertThat(IntervalExtractor.defaults().extract(f, v, e, null, 0)).isEmpty();
    }
}
