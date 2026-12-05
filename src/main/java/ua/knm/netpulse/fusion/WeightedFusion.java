package ua.knm.netpulse.fusion;

import ua.knm.netpulse.domain.Source;

import java.util.List;
import java.util.Map;

/**
 * Метод 3. Зважене злиття: кожне джерело має вагу w_s — його історичну точність
 * (precision відносно еталону). Імовірність події оцінюється за схемою noisy-OR:
 * {@code P = 1 − Π_s (1 − w_s)} по джерелах кластера; подія визнається, якщо {@code P ≥ τ}.
 */
public class WeightedFusion implements EventFusionStrategy {

    private final Map<Source, Double> weights;
    private final double threshold;

    public WeightedFusion(Map<Source, Double> weights, double threshold) {
        this.weights = Map.copyOf(weights);
        this.threshold = threshold;
    }

    @Override
    public String id() {
        return "weighted";
    }

    @Override
    public String label() {
        return "Зважене злиття (noisy-OR за точністю джерел)";
    }

    /**
     * @param c кластер
     * @return імовірність P
     */
    public double probability(FusedEvent c) {
        double q = 1;
        for (Source s : c.sources()) {
            q *= 1 - weights.getOrDefault(s, 0.5);
        }
        return 1 - q;
    }

    @Override
    public List<FusedEvent> select(List<FusedEvent> clusters) {
        return clusters.stream().filter(c -> probability(c) >= threshold).toList();
    }

    /** @return ваги джерел */
    public Map<Source, Double> weights() {
        return weights;
    }
}
