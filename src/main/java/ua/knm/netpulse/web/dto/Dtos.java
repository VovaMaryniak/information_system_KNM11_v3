package ua.knm.netpulse.web.dto;

import ua.knm.netpulse.domain.EventContribution;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.domain.Probe;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * DTO REST API (Java records).
 */
public final class Dtos {

    private Dtos() {
    }

    /** Зонд Atlas. */
    public record ProbeDto(long id, Integer asn, String region, Double lat, Double lon, String status,
                           Instant statusSince, Instant lastConnected, String description, boolean online) {
        public static ProbeDto of(Probe p) {
            return new ProbeDto(p.getId(), p.getAsn(), p.getRegionKey(), p.getLat(), p.getLon(), p.getStatus(),
                    p.getStatusSince(), p.getLastConnected(), p.getDescription(), p.isOnline());
        }
    }

    /** Точка ряду. */
    public record PointDto(Instant ts, Double value, Double normalized, boolean filled) {
    }

    /** Часовий ряд. */
    public record SeriesDto(String entity, String signal, String source, String label, List<PointDto> points) {
    }

    /** Внесок джерела в подію. */
    public record ContributionDto(String source, String signal, String entity, Instant start, Instant end, double depth,
                                  long delayMinutes) {
        public static ContributionDto of(EventContribution c) {
            return new ContributionDto(c.getSource().name(), c.getSignal(), c.getEntityKey(), c.getStart(), c.getEnd(),
                    c.getDepth(), c.getDelayMinutes());
        }
    }

    /** Узгоджена подія (короткий вигляд). */
    public record OutageDto(long id, String entity, String entityName, Instant start, Instant end, long durationMinutes,
                            double depth, double confidence, int sources, int signals, String firstSource,
                            int probesOffline, String detector, String fusion, String relatedEntities) {
        public static OutageDto of(OutageEvent o, String name) {
            return new OutageDto(o.getId(), o.getEntityKey(), name, o.getStart(), o.getEnd(), o.durationMinutes(),
                    o.getDepth(), o.getConfidence(), o.getSourceCount(), o.getSignalCount(),
                    o.getFirstSource() == null ? null : o.getFirstSource().name(), o.getProbesOffline(),
                    o.getDetector(), o.getFusion(), o.getRelatedEntities());
        }
    }

    /** Детальна подія з внесками, зондами та рядами. */
    public record OutageDetailDto(OutageDto event, List<ContributionDto> contributions, List<ProbeDto> offlineProbes,
                                  List<SeriesDto> series) {
    }

    /** Стан сутності на карті. */
    public record EntityStateDto(String key, String type, String name, Double health, Map<String, Double> signals,
                                 Instant latest, Double lat, Double lon) {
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
