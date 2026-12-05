package ua.knm.netpulse.collector.dto;

import java.time.Instant;

/**
 * Зміна стану підключення зонда.
 *
 * @param probeId   ідентифікатор
 * @param ts        час
 * @param connected стан після зміни
 * @param origin    походження (MSM7000 / SNAPSHOT)
 */
public record ProbeStatusChange(long probeId, Instant ts, boolean connected, String origin) {
}
