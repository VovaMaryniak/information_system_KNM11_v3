package ua.knm.netpulse.collector;

import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.domain.Source;

import java.time.Instant;

/**
 * Точка розширення для джерел даних. Нове джерело додається новим Spring-біном,
 * що реалізує цей інтерфейс; планувальник і конвеєр знаходять його автоматично.
 */
public interface SignalCollector {

    /** @return унікальна назва колектора (ioda, atlas, atlas-ping, ripestat) */
    String name();

    /** @return незалежне джерело, до якого належить колектор */
    Source source();

    /**
     * Збирає дані за вікно часу. Реалізація лише читає публічні агреговані дані.
     *
     * @param from     початок вікна (UTC)
     * @param to       кінець вікна (UTC)
     * @param backfill true при завантаженні історії
     * @return зібрані дані
     */
    CollectedBatch collect(Instant from, Instant to, boolean backfill);

    /**
     * @param historyDays запитана глибина історії
     * @return глибина історії, яку колектор реально підтримує
     */
    default int maxHistoryDays(int historyDays) {
        return historyDays;
    }
}
