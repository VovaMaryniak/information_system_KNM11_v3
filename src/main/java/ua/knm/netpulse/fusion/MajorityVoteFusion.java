package ua.knm.netpulse.fusion;

import java.util.List;

/**
 * Метод 2. Голосування більшістю: подія визнається, якщо її підтверджують щонайменше
 * {@code minSources} незалежних джерела або {@code minSignals} різних сигнали.
 */
public class MajorityVoteFusion implements EventFusionStrategy {

    private final int minSources;
    private final int minSignals;

    public MajorityVoteFusion(int minSources, int minSignals) {
        this.minSources = minSources;
        this.minSignals = minSignals;
    }

    @Override
    public String id() {
        return "majority";
    }

    @Override
    public String label() {
        return "Голосування (≥ 2 джерела або сигнали)";
    }

    @Override
    public List<FusedEvent> select(List<FusedEvent> clusters) {
        return clusters.stream()
                .filter(c -> c.sources().size() >= minSources || c.signals().size() >= minSignals)
                .toList();
    }
}
