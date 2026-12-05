package ua.knm.netpulse.fusion;

import ua.knm.netpulse.domain.Source;

import java.util.List;
import java.util.Map;

/**
 * Фабрика стратегій злиття.
 */
public final class FusionFactory {

    /** Ідентифікатори стратегій у порядку експериментів. */
    public static final List<String> ALL = List.of("union", "majority", "weighted");

    private FusionFactory() {
    }

    /**
     * @param id        ідентифікатор
     * @param weights   ваги джерел (для weighted)
     * @param threshold поріг (для weighted)
     * @return стратегія
     */
    public static EventFusionStrategy create(String id, Map<Source, Double> weights, double threshold) {
        return switch (id) {
            case "union" -> new UnionFusion();
            case "majority" -> new MajorityVoteFusion(2, 2);
            case "weighted" -> new WeightedFusion(weights, threshold);
            default -> throw new IllegalArgumentException("Unknown fusion strategy: " + id);
        };
    }

    /**
     * @param spec «all» або перелік через кому
     * @return ідентифікатори
     */
    public static List<String> parse(String spec) {
        if (spec == null || spec.isBlank() || "all".equalsIgnoreCase(spec)) {
            return ALL;
        }
        List<String> ids = List.of(spec.split(",")).stream().map(String::trim).toList();
        ids.forEach(i -> create(i, Map.of(), 0.5));
        return ids;
    }
}
