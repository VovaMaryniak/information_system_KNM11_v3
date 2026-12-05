package ua.knm.netpulse.repository;

import ua.knm.netpulse.domain.Source;

import java.time.Instant;

/**
 * Точка вирівняного часового ряду (сітка 10 хв, UTC).
 *
 * @param entityKey ключ сутності
 * @param signal    ключ сигналу
 * @param ts        початок слоту
 * @param source    джерело
 * @param value     значення
 * @param filled    true, якщо значення інтерпольоване/протягнуте з сусіднього слоту
 */
public record SignalPointRow(String entityKey, String signal, Instant ts, Source source, double value, boolean filled) {
}
