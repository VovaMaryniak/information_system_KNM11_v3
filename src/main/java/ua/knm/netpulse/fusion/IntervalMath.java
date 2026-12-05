package ua.knm.netpulse.fusion;

import java.time.Duration;
import java.time.Instant;

/**
 * Операції над часовими інтервалами: IoU (Intersection over Union) і перевірка
 * перетину з допуском.
 */
public final class IntervalMath {

    private IntervalMath() {
    }

    /**
     * IoU двох інтервалів: |A ∩ B| / |A ∪ B|.
     *
     * @return значення 0..1
     */
    public static double iou(Instant aStart, Instant aEnd, Instant bStart, Instant bEnd) {
        long inter = Math.min(aEnd.getEpochSecond(), bEnd.getEpochSecond()) - Math.max(aStart.getEpochSecond(), bStart.getEpochSecond());
        if (inter <= 0) {
            return 0;
        }
        long union = Math.max(aEnd.getEpochSecond(), bEnd.getEpochSecond()) - Math.min(aStart.getEpochSecond(), bStart.getEpochSecond());
        return union <= 0 ? 0 : (double) inter / union;
    }

    /**
     * Чи перетинаються інтервали з урахуванням допуску (розрив між ними ≤ tolerance).
     *
     * @return true, якщо так
     */
    public static boolean overlaps(Instant aStart, Instant aEnd, Instant bStart, Instant bEnd, Duration tolerance) {
        return !aStart.isAfter(bEnd.plus(tolerance)) && !bStart.isAfter(aEnd.plus(tolerance));
    }
}
