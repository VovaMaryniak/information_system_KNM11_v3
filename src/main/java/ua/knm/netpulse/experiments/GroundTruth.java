package ua.knm.netpulse.experiments;

import ua.knm.netpulse.domain.SourceEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Еталонний набір подій: події, опубліковані IODA ({@code outages/events}), і ручний список
 * відомих інцидентів ({@code data/ground-truth/incidents.csv}).
 * <p>
 * Події IODA однієї сутності, що перетинаються (різні datasource), зливаються в одну.
 * Відкидаються надто короткі (&lt; 10 хв) і надто довгі (&gt; 3 доби) інтервали — останні
 * IODA повертає для «розмитих» багатоденних аномалій.
 */
public final class GroundTruth {

    /** Мінімальна тривалість еталонної події. */
    public static final Duration MIN = Duration.ofMinutes(10);
    /** Максимальна тривалість еталонної події. */
    public static final Duration MAX = Duration.ofDays(3);

    private GroundTruth() {
    }

    /**
     * @param snapshot знімок
     * @return злиті події IODA
     */
    public static List<Interval> fromIoda(Snapshot snapshot) {
        List<Interval> raw = snapshot.nativeEvents().stream()
                .filter(e -> SourceEvent.NATIVE_IODA.equals(e.origin()))
                .filter(e -> e.duration().compareTo(MIN) >= 0 && e.duration().compareTo(MAX) <= 0)
                .sorted(Comparator.comparing(Interval::entity).thenComparing(Interval::start))
                .toList();
        Map<String, List<Interval>> byEntity = new LinkedHashMap<>();
        raw.forEach(e -> byEntity.computeIfAbsent(e.entity(), k -> new ArrayList<>()).add(e));
        List<Interval> out = new ArrayList<>();
        byEntity.forEach((entity, list) -> {
            Instant s = null;
            Instant e = null;
            java.util.Set<String> note = new java.util.LinkedHashSet<>();
            for (Interval x : list) {
                if (s != null && !x.start().isAfter(e)) {
                    e = x.end().isAfter(e) ? x.end() : e;
                    note.add(x.note());
                    continue;
                }
                if (s != null) {
                    out.add(new Interval(entity, s, e, "ioda-native", String.join("+", note)));
                }
                s = x.start();
                e = x.end();
                note = new java.util.LinkedHashSet<>(List.of(x.note()));
            }
            if (s != null) {
                out.add(new Interval(entity, s, e, "ioda-native", String.join("+", note)));
            }
        });
        return out;
    }

    /**
     * Ручний список інцидентів: {@code start_utc,end_utc,entities,description,reference};
     * entities — ключі через «;» (UA, UA-30, AS15895). Рядки з «#» ігноруються.
     *
     * @param csv файл
     * @return події (одна на кожну сутність)
     */
    /**
     * Розбирає час UTC: {@code 2026-10-01T04:00}, {@code 2026-10-01T04:00:00Z} або {@code 2026-10-01 04:00}.
     *
     * @param text рядок
     * @return момент часу
     * @throws IllegalArgumentException якщо формат не розпізнано
     */
    static Instant parseUtc(String text) {
        String t = text.trim().replace(' ', 'T');
        try {
            return t.endsWith("Z") ? Instant.parse(t) : LocalDateTime.parse(t).toInstant(ZoneOffset.UTC);
        } catch (java.time.format.DateTimeParseException ex) {
            throw new IllegalArgumentException("Некоректний час у ground truth: '" + text + "' (очікується ISO-8601 UTC)", ex);
        }
    }

    public static List<Interval> manual(Path csv) {
        List<Interval> out = new ArrayList<>();
        if (csv == null || !Files.exists(csv)) {
            return out;
        }
        try {
            for (String[] c : SnapshotIO.csv(csv)) {
                if (c.length < 3 || c[0].isBlank() || c[0].trim().equalsIgnoreCase("start_utc")) {
                    continue; // порожній рядок або заголовок (може стояти після коментарів)
                }
                Instant s = parseUtc(c[0]);
                Instant e = parseUtc(c[1]);
                String desc = c.length > 3 ? c[3].trim() : "";
                for (String ent : c[2].split(";")) {
                    if (!ent.isBlank()) {
                        out.add(new Interval(ent.trim(), s, e, "manual", desc));
                    }
                }
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return out;
    }
}
