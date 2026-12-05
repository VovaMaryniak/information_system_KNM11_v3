package ua.knm.netpulse.collector.dto;

import java.time.Instant;

/**
 * Сире спостереження з нативною гранулярністю джерела (до вирівнювання).
 *
 * @param entityKey   канонічний ключ сутності (UA, UA-30, AS15895) або {@code probe:ID}
 * @param signal      ключ сигналу
 * @param ts          час початку інтервалу спостереження (UTC)
 * @param value       значення
 * @param stepSeconds нативний крок джерела
 */
public record RawObservation(String entityKey, String signal, Instant ts, double value, int stepSeconds) {
}
