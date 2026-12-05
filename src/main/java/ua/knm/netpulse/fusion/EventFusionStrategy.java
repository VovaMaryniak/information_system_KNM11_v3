package ua.knm.netpulse.fusion;

import java.util.List;

/**
 * Стратегія злиття подій різних джерел в узгоджені події відключення.
 */
public interface EventFusionStrategy {

    /** @return ідентифікатор (union, majority, weighted) */
    String id();

    /** @return людська назва */
    String label();

    /**
     * @param clusters кластери подій (після групування за сутністю і часом)
     * @return кластери, які стратегія визнає подіями відключення
     */
    List<FusedEvent> select(List<FusedEvent> clusters);
}
