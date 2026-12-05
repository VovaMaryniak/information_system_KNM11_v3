package ua.knm.netpulse.detection;

import java.util.List;

/**
 * Детектор аномалій (падінь) в одному вирівняному ряді. Значення ряду вже орієнтовані так,
 * що погіршення — це падіння (див. {@link ua.knm.netpulse.domain.SignalType#healthValue}).
 */
public interface AnomalyDetector {

    /** @return ідентифікатор методу (threshold, robust-z, cusum, stl) */
    String id();

    /** @return людська назва методу */
    String label();

    /**
     * Виявляє аномалії.
     *
     * @param values   ряд на сітці (NaN — пропуск)
     * @param evalFrom індекс, з якого шукати аномалії (раніше — лише історія для базового рівня)
     * @return інтервали аномалій, що закінчуються не раніше {@code evalFrom}
     */
    List<Anomaly> detect(double[] values, int evalFrom);
}
