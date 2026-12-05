package ua.knm.netpulse.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Розбір часових параметрів запиту: ISO-8601 instant ({@code 2026-12-01T10:00:00Z}),
 * локальний час UTC ({@code 2026-12-01T10:00}) або дата ({@code 2026-12-01}).
 */
public final class TimeParams {

    private TimeParams() {
    }

    /**
     * @param value        значення параметра
     * @param defaultValue значення за замовчуванням
     * @return момент часу
     */
    public static Instant parse(String value, Instant defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String v = value.trim();
        try {
            if (v.length() == 10) {
                return LocalDate.parse(v).atStartOfDay().toInstant(ZoneOffset.UTC);
            }
            if (v.endsWith("Z") || v.contains("+")) {
                return Instant.parse(v);
            }
            return LocalDateTime.parse(v).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid time '" + value + "': use ISO-8601, e.g. 2026-12-01 or 2026-12-01T10:00:00Z", e);
        }
    }
}
