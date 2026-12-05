package ua.knm.netpulse.fusion;

import java.util.List;

/** Метод 1. Об'єднання: будь-яке джерело породжує подію. */
public class UnionFusion implements EventFusionStrategy {
    @Override
    public String id() {
        return "union";
    }

    @Override
    public String label() {
        return "Об'єднання (будь-яке джерело)";
    }

    @Override
    public List<FusedEvent> select(List<FusedEvent> clusters) {
        return clusters;
    }
}
