package ua.knm.netpulse.detection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Фабрика детекторів з параметрами (для конфігурації та аналізу чутливості).
 * Параметри: {@code threshold.k}, {@code threshold.days}, {@code robust-z.z}, {@code robust-z.days},
 * {@code cusum.drift}, {@code cusum.h}, {@code stl.z}, {@code stl.cycles}, {@code minDepth}, {@code minLength}.
 */
public final class DetectorFactory {

    /** Ідентифікатори всіх методів у порядку експериментів. */
    public static final List<String> ALL = List.of("threshold", "robust-z", "cusum", "stl");

    /** Значення параметрів за замовчуванням. */
    public static final Map<String, Double> DEFAULTS;

    static {
        Map<String, Double> d = new LinkedHashMap<>();
        d.put("threshold.k", 0.8);
        d.put("threshold.days", 7.0);
        d.put("robust-z.z", 4.0);
        d.put("robust-z.days", 7.0);
        d.put("robust-z.minDrop", 0.1);
        d.put("cusum.drift", 0.08);
        d.put("cusum.h", 0.6);
        d.put("cusum.days", 7.0);
        d.put("stl.z", 5.0);
        d.put("stl.cycles", 7.0);
        d.put("stl.minDrop", 0.1);
        d.put("minLength", 2.0);
        d.put("maxGap", 1.0);
        d.put("minDepth", 0.1);
        DEFAULTS = Map.copyOf(d);
    }

    private DetectorFactory() {
    }

    /**
     * Створює детектор.
     *
     * @param id        ідентифікатор методу
     * @param overrides параметри, що перекривають значення за замовчуванням
     * @return детектор
     */
    public static AnomalyDetector create(String id, Map<String, Double> overrides) {
        Map<String, Double> p = new LinkedHashMap<>(DEFAULTS);
        if (overrides != null) {
            p.putAll(overrides);
        }
        IntervalExtractor ex = new IntervalExtractor(p.get("minLength").intValue(), p.get("maxGap").intValue(), p.get("minDepth"));
        return switch (id) {
            case "threshold" -> new ThresholdDetector(p.get("threshold.k"), p.get("threshold.days").intValue(), ex);
            case "robust-z" -> new RobustZScoreDetector(p.get("robust-z.z"), p.get("robust-z.minDrop"),
                    p.get("robust-z.days").intValue(), ex);
            case "cusum" -> new CusumDetector(p.get("cusum.drift"), p.get("cusum.h"), p.get("cusum.days").intValue(), ex);
            case "stl" -> new StlDetector(144, p.get("stl.cycles").intValue(), p.get("stl.z"), p.get("stl.minDrop"), ex);
            default -> throw new IllegalArgumentException("Unknown detector: " + id);
        };
    }

    /**
     * Розбирає перелік детекторів з CLI/API.
     *
     * @param spec «all» або перелік через кому
     * @return ідентифікатори
     */
    public static List<String> parse(String spec) {
        if (spec == null || spec.isBlank() || "all".equalsIgnoreCase(spec)) {
            return ALL;
        }
        List<String> ids = List.of(spec.split(","));
        ids.forEach(i -> create(i.trim(), null));
        return ids.stream().map(String::trim).toList();
    }
}
