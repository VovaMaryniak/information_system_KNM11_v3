package ua.knm.netpulse.fusion;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Групує події різних джерел в кластери: події однієї сутності об'єднуються, якщо
 * їхні інтервали перетинаються з допуском ±tolerance (режим TOLERANCE) або мають
 * IoU ≥ minIou (режим IOU). Кластер «росте» разом із межами.
 */
public final class EventClusterer {

    /** Критерій збігу інтервалів. */
    public enum Mode { TOLERANCE, IOU }

    private final Mode mode;
    private final Duration tolerance;
    private final double minIou;

    public EventClusterer(Mode mode, Duration tolerance, double minIou) {
        this.mode = mode;
        this.tolerance = tolerance;
        this.minIou = minIou;
    }

    /** @return кластеризатор з допуском ±30 хв */
    public static EventClusterer defaults() {
        return new EventClusterer(Mode.TOLERANCE, Duration.ofMinutes(30), 0.1);
    }

    /**
     * @param events події (будь-який порядок)
     * @return кластери, впорядковані за сутністю і часом
     */
    public List<FusedEvent> cluster(List<EventView> events) {
        Map<String, List<EventView>> byEntity = new LinkedHashMap<>();
        events.stream().sorted(Comparator.comparing(EventView::entityKey).thenComparing(EventView::start))
                .forEach(e -> byEntity.computeIfAbsent(e.entityKey(), k -> new ArrayList<>()).add(e));
        List<FusedEvent> out = new ArrayList<>();
        for (Map.Entry<String, List<EventView>> en : byEntity.entrySet()) {
            List<EventView> current = new ArrayList<>();
            Instant cs = null;
            Instant ce = null;
            for (EventView e : en.getValue()) {
                if (current.isEmpty() || matches(cs, ce, e)) {
                    current.add(e);
                    cs = cs == null || e.start().isBefore(cs) ? e.start() : cs;
                    ce = ce == null || e.end().isAfter(ce) ? e.end() : ce;
                } else {
                    out.add(new FusedEvent(en.getKey(), List.copyOf(current)));
                    current.clear();
                    current.add(e);
                    cs = e.start();
                    ce = e.end();
                }
            }
            if (!current.isEmpty()) {
                out.add(new FusedEvent(en.getKey(), List.copyOf(current)));
            }
        }
        return out;
    }

    private boolean matches(Instant cs, Instant ce, EventView e) {
        return switch (mode) {
            case TOLERANCE -> IntervalMath.overlaps(cs, ce, e.start(), e.end(), tolerance);
            case IOU -> IntervalMath.iou(cs, ce, e.start(), e.end()) >= minIou;
        };
    }
}
