package ua.knm.netpulse.analytics;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.domain.EventContribution;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.repository.OutageEventRepository;
import ua.knm.netpulse.ui.HealthStatus;
import ua.knm.netpulse.ui.HumanFormatter;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Аналітика узгоджених подій: статистика по областях і провайдерах, стійкість провайдерів,
 * добово-тижневі патерни, порівняння джерел.
 */
@Service
public class OutageAnalyticsService {

    /** Часовий пояс для добових патернів. */
    public static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");

    /**
     * Статистика відключень сутності. Поля після {@code lastOutage} — людські підписи
     * для інтерфейсу (статус, тексти тривалостей); сирі значення залишаються поруч.
     */
    public record EntityStats(String entityKey, String name, int outages, long downtimeMinutes, double meanDurationMinutes,
                              double medianDurationMinutes, double maxDepth, double meanDepth, double meanConfidence,
                              double availabilityPct, Double healthIndex, Instant lastOutage,
                              String statusKey, String statusLabel, String downtimeText, String meanDurationText,
                              String availabilityText, String outagesText, String nameLocative) {
    }

    /** Статистика джерела. */
    public record SourceStats(Source source, int events, int firstDetections, double firstShare, double meanDelayMinutes,
                              int uniqueEvents, double uniqueShare) {
    }

    /** Теплова карта «день тижня × година» (за київським часом). */
    public record Heatmap(int[][] counts, long[][] downtimeMinutes, List<String> days) {
    }

    private final OutageEventRepository outages;
    private final EntityRegistry registry;
    private final HealthIndexService health;
    private final HumanFormatter human;

    public OutageAnalyticsService(OutageEventRepository outages, EntityRegistry registry, HealthIndexService health,
                                  HumanFormatter human) {
        this.outages = outages;
        this.registry = registry;
        this.health = health;
        this.human = human;
    }

    /**
     * @return події методу в періоді з мінімальною достовірністю
     */
    @Transactional(readOnly = true)
    public List<OutageEvent> events(String detector, String fusion, Instant from, Instant to, double minConfidence) {
        return outages.search(detector, fusion, from, to, minConfidence);
    }

    /**
     * Статистика по сутностях заданого типу, впорядкована від найменш стійких.
     *
     * @return список статистик
     */
    @Transactional(readOnly = true)
    public List<EntityStats> entityStats(EntityType type, String detector, String fusion, Instant from, Instant to, double minConf) {
        Map<String, List<OutageEvent>> by = events(detector, fusion, from, to, minConf).stream()
                .collect(Collectors.groupingBy(OutageEvent::getEntityKey));
        Map<String, HealthIndexService.Health> h = health.compute(null);
        long period = Math.max(1, Duration.between(from, to).toMinutes());
        List<EntityStats> out = new ArrayList<>();
        for (MonitoredEntity e : registry.byType(type)) {
            List<OutageEvent> list = by.getOrDefault(e.getKey(), List.of());
            long down = mergedDowntime(list, from, to);
            double[] durs = list.stream().mapToDouble(OutageEvent::durationMinutes).sorted().toArray();
            double median = durs.length == 0 ? 0 : durs.length % 2 == 1 ? durs[durs.length / 2]
                    : (durs[durs.length / 2 - 1] + durs[durs.length / 2]) / 2;
            double mean = round(list.stream().mapToLong(OutageEvent::durationMinutes).average().orElse(0));
            double availability = round(100.0 * (1 - (double) down / period));
            Double index = h.containsKey(e.getKey()) ? h.get(e.getKey()).index() : null;
            HealthStatus st = human.status(index);
            out.add(new EntityStats(e.getKey(), e.getNameUk(), list.size(), down, mean, round(median),
                    round(list.stream().mapToDouble(OutageEvent::getDepth).max().orElse(0)),
                    round(list.stream().mapToDouble(OutageEvent::getDepth).average().orElse(0)),
                    round(list.stream().mapToDouble(OutageEvent::getConfidence).average().orElse(0)),
                    availability, index,
                    list.stream().map(OutageEvent::getStart).max(Comparator.naturalOrder()).orElse(null),
                    st.key(), human.label(st), list.isEmpty() ? "—" : human.duration(down),
                    list.isEmpty() ? "—" : human.duration(Math.round(mean)), human.availability(availability),
                    human.count(list.size(), "outage"), human.locative(e.getKey(), e.getNameUk())));
        }
        out.sort(Comparator.comparingDouble(EntityStats::availabilityPct).thenComparing(EntityStats::entityKey));
        return out;
    }

    /** Сумарний час відключень без подвійного врахування перекриттів. */
    static long mergedDowntime(List<OutageEvent> list, Instant from, Instant to) {
        List<long[]> iv = list.stream()
                .map(o -> new long[]{Math.max(o.getStart().getEpochSecond(), from.getEpochSecond()),
                        Math.min(o.getEnd().getEpochSecond(), to.getEpochSecond())})
                .filter(a -> a[1] > a[0]).sorted(Comparator.comparingLong(a -> a[0])).toList();
        long total = 0;
        long cs = -1;
        long ce = -1;
        for (long[] a : iv) {
            if (a[0] > ce) {
                total += ce - cs;
                cs = a[0];
                ce = a[1];
            } else {
                ce = Math.max(ce, a[1]);
            }
        }
        total += ce - cs;
        return total / 60;
    }

    /**
     * Теплова карта відключень (кількість початків і хвилини простою) за київським часом.
     *
     * @return матриця 7 × 24
     */
    @Transactional(readOnly = true)
    public Heatmap heatmap(String detector, String fusion, Instant from, Instant to, double minConf, String entity) {
        int[][] counts = new int[7][24];
        long[][] minutes = new long[7][24];
        for (OutageEvent o : events(detector, fusion, from, to, minConf)) {
            if (entity != null && !entity.isBlank() && !entity.equals(o.getEntityKey())) {
                continue;
            }
            ZonedDateTime s = o.getStart().atZone(KYIV);
            counts[s.getDayOfWeek().getValue() - 1][s.getHour()]++;
            for (Instant t = o.getStart(); t.isBefore(o.getEnd()); t = t.plus(Duration.ofMinutes(10))) {
                ZonedDateTime z = t.atZone(KYIV);
                minutes[z.getDayOfWeek().getValue() - 1][z.getHour()] += 10;
            }
        }
        return new Heatmap(counts, minutes, List.of("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Нд"));
    }

    /**
     * Порівняння джерел: частка подій, у яких джерело виявило збій першим, середня затримка,
     * частка подій, видимих лише цьому джерелу.
     *
     * @return статистика по джерелах
     */
    @Transactional(readOnly = true)
    public List<SourceStats> sources(String detector, String fusion, Instant from, Instant to, double minConf) {
        List<OutageEvent> list = outages.searchWithContributions(detector, fusion, from, to).stream()
                .filter(o -> o.getConfidence() >= minConf).toList();
        Map<Source, int[]> agg = new EnumMap<>(Source.class); // events, first, unique
        Map<Source, List<Long>> delays = new EnumMap<>(Source.class);
        for (OutageEvent o : list) {
            Map<Source, Long> minDelay = new LinkedHashMap<>();
            for (EventContribution c : o.getContributions()) {
                minDelay.merge(c.getSource(), c.getDelayMinutes(), Math::min);
            }
            Set<Source> srcs = minDelay.keySet();
            for (Source s : srcs) {
                int[] a = agg.computeIfAbsent(s, x -> new int[3]);
                a[0]++;
                if (s == o.getFirstSource()) {
                    a[1]++;
                }
                if (srcs.size() == 1) {
                    a[2]++;
                }
                if (srcs.size() > 1) {
                    delays.computeIfAbsent(s, x -> new ArrayList<>()).add(minDelay.get(s));
                }
            }
        }
        int total = Math.max(1, list.size());
        List<SourceStats> out = new ArrayList<>();
        agg.forEach((s, a) -> out.add(new SourceStats(s, a[0], a[1], round((double) a[1] / total), round(
                delays.getOrDefault(s, List.of()).stream().mapToLong(Long::longValue).average().orElse(0)),
                a[2], round(a[0] == 0 ? 0 : (double) a[2] / a[0]))));
        return out;
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
