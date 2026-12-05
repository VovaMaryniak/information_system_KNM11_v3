package ua.knm.netpulse.detection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ua.knm.netpulse.support.TestData;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Перевірка всіх детекторів на синтетичних рядах з добовою сезонністю. */
class DetectorsTest {

    static final int DAYS = 10;
    static final int DROP_START = 9 * 144 + 60;
    static final int DROP_END = DROP_START + 12; // 2 години

    @ParameterizedTest
    @ValueSource(strings = {"threshold", "robust-z", "cusum", "stl"})
    void detectsDeepDrop(String id) {
        double[] v = TestData.daily(DAYS, 1000, 0.3, 0.01, 1);
        TestData.drop(v, DROP_START, DROP_END, 0.6);
        List<Anomaly> found = DetectorFactory.create(id, null).detect(v, 7 * 144);
        assertThat(found).anySatisfy(a -> {
            assertThat(a.start()).isBetween(DROP_START - 3, DROP_START + 3);
            assertThat(a.end()).isBetween(DROP_END - 3, DROP_END + 3);
            assertThat(a.depth()).isBetween(0.45, 0.75);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"threshold", "robust-z", "cusum", "stl"})
    void quietOnCleanSeasonalSeries(String id) {
        double[] v = TestData.daily(DAYS, 1000, 0.3, 0.01, 2);
        assertThat(DetectorFactory.create(id, null).detect(v, 7 * 144)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"threshold", "robust-z", "cusum", "stl"})
    void toleratesMissingValues(String id) {
        double[] v = TestData.daily(DAYS, 1000, 0.3, 0.01, 3);
        for (int i = 0; i < v.length; i += 7) {
            v[i] = Double.NaN;
        }
        TestData.drop(v, DROP_START, DROP_END, 0.8);
        assertThat(DetectorFactory.create(id, null).detect(v, 7 * 144)).isNotEmpty();
    }

    @Test
    void ignoresAnomaliesBeforeEvaluationStart() {
        double[] v = TestData.daily(DAYS, 1000, 0.3, 0.01, 4);
        TestData.drop(v, 8 * 144, 8 * 144 + 12, 0.7);
        assertThat(DetectorFactory.create("threshold", null).detect(v, 9 * 144)).isEmpty();
    }

    @Test
    void thresholdParameterControlsSensitivity() {
        double[] v = TestData.daily(DAYS, 1000, 0.3, 0.01, 5);
        TestData.drop(v, DROP_START, DROP_END, 0.15);
        assertThat(DetectorFactory.create("threshold", Map.of("threshold.k", 0.8)).detect(v, 7 * 144)).isEmpty();
        assertThat(DetectorFactory.create("threshold", Map.of("threshold.k", 0.9, "minDepth", 0.05)).detect(v, 7 * 144)).isNotEmpty();
    }

    @Test
    void cusumAccumulatesSmallPersistentDrop() {
        double[] v = TestData.daily(DAYS, 1000, 0.3, 0.005, 6);
        TestData.drop(v, DROP_START, DROP_START + 30, 0.15);
        assertThat(DetectorFactory.create("cusum", Map.of("minDepth", 0.05)).detect(v, 7 * 144)).isNotEmpty();
        assertThat(DetectorFactory.create("threshold", null).detect(v, 7 * 144)).isEmpty();
    }

    @Test
    void stlDecompositionRecoversSeasonality() {
        double[] v = TestData.daily(DAYS, 1000, 0.3, 0.0, 7);
        StlDetector stl = (StlDetector) DetectorFactory.create("stl", null);
        StlDetector.Decomposition d = stl.decompose(v);
        int i = 5 * 144 + 36; // пік синусоїди
        assertThat(d.trend()[i] + d.seasonal()[i]).isCloseTo(v[i], org.assertj.core.data.Percentage.withPercentage(3));
        assertThat(d.seasonal()[i]).isGreaterThan(200);
    }

    @Test
    void stlNeedsTwoPeriodsOfData() {
        assertThat(DetectorFactory.create("stl", null).detect(TestData.daily(1, 100, 0.1, 0, 1), 0)).isEmpty();
    }

    @Test
    void stlHelpers() {
        assertThat(StlDetector.movingAverage(new double[]{1, 2, 3, 4, 5}, 3)[2]).isEqualTo(3);
        assertThat(StlDetector.movingMedian(new double[]{1, 100, 3, 4, 5}, 3)[1]).isEqualTo(3);
        double[] f = StlDetector.interpolate(new double[]{Double.NaN, 2, Double.NaN, 4, Double.NaN});
        assertThat(f).containsExactly(2, 2, 3, 4, 4);
        assertThat(StlDetector.interpolate(new double[]{Double.NaN})).containsExactly(0);
    }

    @Test
    void factoryParsesAndRejectsUnknown() {
        assertThat(DetectorFactory.parse("all")).hasSize(4);
        assertThat(DetectorFactory.parse("cusum, stl")).containsExactly("cusum", "stl");
        assertThatThrownBy(() -> DetectorFactory.create("magic", null)).isInstanceOf(IllegalArgumentException.class);
        for (String id : DetectorFactory.ALL) {
            AnomalyDetector d = DetectorFactory.create(id, null);
            assertThat(d.id()).isEqualTo(id);
            assertThat(d.label()).isNotBlank();
        }
    }
}
