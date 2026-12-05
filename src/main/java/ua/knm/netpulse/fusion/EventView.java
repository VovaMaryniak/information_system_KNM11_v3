package ua.knm.netpulse.fusion;

import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.domain.SourceEvent;

import java.time.Instant;

/**
 * Незалежне від JPA подання події джерела для алгоритмів злиття й експериментів.
 *
 * @param id            ідентифікатор події джерела (може бути null)
 * @param source        джерело
 * @param entityKey     сутність
 * @param signal        сигнал
 * @param start         початок
 * @param end           кінець
 * @param depth         глибина 0..1
 * @param probesOffline кількість відключених зондів (для Atlas)
 */
public record EventView(Long id, Source source, String entityKey, String signal, Instant start, Instant end,
                        double depth, int probesOffline) {

    /**
     * @param e подія джерела
     * @return подання
     */
    public static EventView of(SourceEvent e) {
        return new EventView(e.getId(), e.getSource(), e.getEntityKey(), e.getSignal(), e.getStart(), e.getEnd(),
                e.getDepth(), e.getProbesOffline());
    }
}
