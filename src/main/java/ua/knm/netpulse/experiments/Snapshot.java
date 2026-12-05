package ua.knm.netpulse.experiments;

import ua.knm.netpulse.detection.SeriesView;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Знімок даних для відтворюваних експериментів.
 *
 * @param name         назва (каталог)
 * @param from         початок
 * @param to           кінець
 * @param grid         крок сітки
 * @param series       ряди «entity|signal» → вирівняний ряд
 * @param nativeEvents події, опубліковані IODA (еталон)
 * @param probes       зонди: id → [asn, region]
 * @param probeEvents  події підключення зондів
 */
public record Snapshot(String name, Instant from, Instant to, Duration grid, Map<String, SeriesView> series,
                       List<Interval> nativeEvents, Map<Long, String[]> probes, List<long[]> probeEvents) {
}
