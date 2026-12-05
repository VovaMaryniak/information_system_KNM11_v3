package ua.knm.netpulse.collector.dto;

import java.time.Instant;

/**
 * Опис зонда RIPE Atlas з {@code /probes/}.
 */
public record ProbeInfo(long id, Integer asn, Double lat, Double lon, String status, Instant statusSince,
                        Instant lastConnected, String description, boolean anchor) {
}
