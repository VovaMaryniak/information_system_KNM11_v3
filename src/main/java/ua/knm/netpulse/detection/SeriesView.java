package ua.knm.netpulse.detection;

import ua.knm.netpulse.domain.SignalType;

import java.time.Duration;
import java.time.Instant;

/**
 * Вирівняний ряд однієї сутності й одного сигналу, готовий до виявлення.
 *
 * @param entityKey ключ сутності
 * @param signal    сигнал
 * @param start     час першого слоту
 * @param step      крок сітки
 * @param raw       сирі значення (NaN — пропуск)
 */
public record SeriesView(String entityKey, SignalType signal, Instant start, Duration step, double[] raw) {

    /** @return значення, орієнтовані на падіння (для RTT/втрат — перетворені) */
    public double[] health() {
        double[] h = new double[raw.length];
        for (int i = 0; i < raw.length; i++) {
            h[i] = signal.healthValue(raw[i]);
        }
        return h;
    }

    /**
     * @param index індекс слоту
     * @return час слоту
     */
    public Instant timeAt(int index) {
        return start.plus(step.multipliedBy(index));
    }

    /**
     * @param t час
     * @return індекс слоту (може бути поза межами)
     */
    public int indexOf(Instant t) {
        return (int) Duration.between(start, t).dividedBy(step);
    }
}
