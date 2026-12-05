package ua.knm.netpulse.experiments;

import java.time.Duration;
import java.time.Instant;

/**
 * Інтервал події для оцінювання: сутність, межі і походження (метод або джерело еталону).
 *
 * @param entity сутність
 * @param start  початок
 * @param end    кінець
 * @param origin походження (ioda-native, manual, synthetic, назва методу)
 * @param note   опис
 */
public record Interval(String entity, Instant start, Instant end, String origin, String note) {

    /** @return тривалість */
    public Duration duration() {
        return Duration.between(start, end);
    }
}
