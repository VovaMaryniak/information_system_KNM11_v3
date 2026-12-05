package ua.knm.netpulse.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/** Допоміжні дані для тестів: фікстури API і синтетичні ряди. */
public final class TestData {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private TestData() {
    }

    /** @return текст фікстури з {@code src/test/resources/api-samples/} */
    public static String fixture(String path) {
        try (InputStream in = TestData.class.getResourceAsStream("/api-samples/" + path)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** @return JSON фікстури */
    public static JsonNode json(String path) {
        try {
            return MAPPER.readTree(fixture(path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Ряд з добовою сезонністю (144 слоти на добу) і шумом.
     *
     * @param days      кількість днів
     * @param base      середній рівень
     * @param amplitude амплітуда добового коливання (частка)
     * @param noise     відносний шум
     * @param seed      seed
     * @return значення
     */
    public static double[] daily(int days, double base, double amplitude, double noise, long seed) {
        Random r = new Random(seed);
        double[] v = new double[days * 144];
        for (int i = 0; i < v.length; i++) {
            double season = 1 + amplitude * Math.sin(2 * Math.PI * (i % 144) / 144.0);
            v[i] = base * season * (1 + noise * r.nextGaussian());
        }
        return v;
    }

    /** Множить значення [from, to) на (1 - depth). */
    public static void drop(double[] v, int from, int to, double depth) {
        for (int i = from; i < to; i++) {
            v[i] *= 1 - depth;
        }
    }
}
