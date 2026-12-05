package ua.knm.netpulse.collector.dto;

import java.time.Instant;

/**
 * Подія, опублікована самим джерелом (напр. IODA outages/events).
 *
 * @param entityKey канонічний ключ
 * @param signal    сигнал, у якому джерело виявило подію
 * @param start     початок
 * @param end       кінець
 * @param score     оцінка джерела
 * @param detector  тип нативної події ({@code ioda-native}, {@code ioda-alert})
 */
public record SourceEventDraft(String entityKey, String signal, Instant start, Instant end, double score, String detector) {
}
