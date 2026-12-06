package ua.knm.netpulse.web.dto;

import ua.knm.netpulse.domain.EventContribution;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.ui.ConfidenceLevel;
import ua.knm.netpulse.ui.HealthStatus;
import ua.knm.netpulse.ui.HumanFormatter;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * DTO REST API (Java records).
 * <p>
 * Сирі значення (глибина 0..1, достовірність, UTC, коди) не змінюються; поруч додано
 * людські поля для інтерфейсу ({@code statusLabel}, {@code summaryText}, {@code durationText}…),
 * сформовані {@link HumanFormatter}.
 */
public final class Dtos {

    private Dtos() {
    }

    /** Зонд (датчик) Atlas; {@code providerName} і {@code regionName} — людські назви. */
    public record ProbeDto(long id, Integer asn, String region, Double lat, Double lon, String status,
                           Instant statusSince, Instant lastConnected, String description, boolean online,
                           String providerName, String regionName) {
        public static ProbeDto of(Probe p) {
            return of(p, null, null);
        }

        public static ProbeDto of(Probe p, String providerName, String regionName) {
            return new ProbeDto(p.getId(), p.getAsn(), p.getRegionKey(), p.getLat(), p.getLon(), p.getStatus(),
                    p.getStatusSince(), p.getLastConnected(), p.getDescription(), p.isOnline(), providerName, regionName);
        }
    }

    /** Точка ряду. */
    public record PointDto(Instant ts, Double value, Double normalized, boolean filled) {
    }

    /**
     * Часовий ряд. {@code label} — технічна назва, {@code name} і {@code hint} — для користувача.
     */
    public record SeriesDto(String entity, String signal, String source, String label, List<PointDto> points,
                            String name, String hint, String sourceName) {
    }

    /** Внесок джерела в подію. */
    public record ContributionDto(String source, String signal, String entity, Instant start, Instant end, double depth,
                                  long delayMinutes, String sourceName, String signalName, String rangeText,
                                  String delayText, String dropText) {
        public static ContributionDto of(EventContribution c, HumanFormatter h) {
            return new ContributionDto(c.getSource().name(), c.getSignal(), c.getEntityKey(), c.getStart(), c.getEnd(),
                    c.getDepth(), c.getDelayMinutes(), h.sourceName(c.getSource()), h.signalName(c.getSignal()),
                    h.range(c.getStart(), c.getEnd()),
                    c.getDelayMinutes() == 0 ? h.msg("event.sources.first")
                            : h.msg("event.sources.later", h.duration(c.getDelayMinutes())),
                    h.dropFromNormal(c.getDepth()));
        }
    }

    /**
     * Узгоджена подія (збій зв’язку). Перші 15 полів — сирі дані, далі — людські підписи:
     * статус за глибиною падіння, рівень впевненості, тексти часу й тривалості, опис одним реченням.
     */
    public record OutageDto(long id, String entity, String entityName, Instant start, Instant end, long durationMinutes,
                            double depth, double confidence, int sources, int signals, String firstSource,
                            int probesOffline, String detector, String fusion, String relatedEntities,
                            String entityType, String statusKey, String statusLabel, int severity,
                            String confidenceKey, String confidenceLabel, String confidenceHint, boolean ongoing,
                            String whenText, String startText, String durationText, String dropText,
                            String firstSourceName, String summaryText, String entityLocative) {

        /**
         * @param o          подія
         * @param name       назва сутності
         * @param h          форматер
         * @param latestData момент найсвіжіших даних (для ознаки «триває»)
         * @return DTO
         */
        public static OutageDto of(OutageEvent o, String name, HumanFormatter h, Instant latestData) {
            HealthStatus st = h.statusForDrop(o.getDepth());
            ConfidenceLevel cl = h.confidence(o.getConfidence());
            boolean ongoing = h.isOngoing(o.getEnd(), latestData);
            return new OutageDto(o.getId(), o.getEntityKey(), name, o.getStart(), o.getEnd(), o.durationMinutes(),
                    o.getDepth(), o.getConfidence(), o.getSourceCount(), o.getSignalCount(),
                    o.getFirstSource() == null ? null : o.getFirstSource().name(), o.getProbesOffline(),
                    o.getDetector(), o.getFusion(), o.getRelatedEntities(),
                    EntityType.ofKey(o.getEntityKey()).name(), st.key(), h.label(st), st.severity(),
                    cl.key(), h.label(cl), h.confidenceHint(o.getConfidence()), ongoing,
                    h.range(o.getStart(), o.getEnd()), h.relative(o.getStart()),
                    ongoing ? h.duration(o.getStart(), h.now()) : h.duration(o.durationMinutes()),
                    h.dropFromNormal(o.getDepth()),
                    o.getFirstSource() == null ? null : h.sourceName(o.getFirstSource()),
                    h.outageSummary(name, o.getStart(), o.getEnd(), o.getDepth(), o.getSourceCount(),
                            o.getProbesOffline(), ongoing), h.locative(o.getEntityKey(), name));
        }
    }

    /** Детальна подія з внесками, зондами та рядами. */
    public record OutageDetailDto(OutageDto event, List<ContributionDto> contributions, List<ProbeDto> offlineProbes,
                                  List<SeriesDto> series) {
    }

    /**
     * Стан сутності на карті. {@code signals} — сирі відношення до норми за сигналами;
     * {@code statusLabel} і {@code mainCause} — для людини.
     */
    public record EntityStateDto(String key, String type, String name, Double health, Map<String, Double> signals,
                                 Instant latest, Double lat, Double lon, String statusKey, String statusLabel,
                                 String mainCause, String latestText, String nameLocative) {
    }

    /** Знімок стану мережі (для «програвача» історії). */
    public record MapStateDto(Instant at, List<EntityStateDto> entities, List<ProbeStateDto> probes,
                              List<OutageDto> activeOutages) {
    }

    /** Стан зонда в момент часу. */
    public record ProbeStateDto(long id, Double lat, Double lon, String region, Integer asn, Boolean online) {
    }

    /** Результат ручного запуску збору. */
    public record CollectResponse(String status, List<String> collectors, String mode, String message) {
    }
}
