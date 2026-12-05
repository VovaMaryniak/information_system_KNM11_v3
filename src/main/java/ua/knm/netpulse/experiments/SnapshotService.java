package ua.knm.netpulse.experiments;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.domain.SourceEvent;
import ua.knm.netpulse.normalizer.TimeSeriesAligner;
import ua.knm.netpulse.repository.ProbeRepository;
import ua.knm.netpulse.repository.ProbeStatusEventRepository;
import ua.knm.netpulse.repository.SignalPointRow;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.repository.SourceEventRepository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * Експорт даних з БД у знімок для відтворюваних експериментів.
 */
@Service
public class SnapshotService {

    private static final Logger log = LoggerFactory.getLogger(SnapshotService.class);

    private final SignalStore store;
    private final SourceEventRepository events;
    private final ProbeRepository probes;
    private final ProbeStatusEventRepository statusEvents;
    private final NetPulseProperties props;

    public SnapshotService(SignalStore store, SourceEventRepository events, ProbeRepository probes,
                           ProbeStatusEventRepository statusEvents, NetPulseProperties props) {
        this.store = store;
        this.events = events;
        this.probes = probes;
        this.statusEvents = statusEvents;
        this.props = props;
    }

    /** @return каталог знімка за замовчуванням {@code data/snapshot-YYYY-MM-DD} */
    public static Path defaultDir() {
        return Path.of("data", "snapshot-" + LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * Експортує всі дані за останні {@code days} днів.
     *
     * @param dir  каталог
     * @param days глибина
     * @return каталог знімка
     */
    @Transactional(readOnly = true)
    public Path export(Path dir, int days) {
        Instant to = TimeSeriesAligner.floor(Instant.now(), props.getGrid());
        Instant from = TimeSeriesAligner.floor(to.minus(Duration.ofDays(days)), Duration.ofDays(1));
        long points = 0;
        try (SnapshotIO.Writer w = new SnapshotIO.Writer(dir)) {
            for (Instant a = from; a.isBefore(to); a = a.plus(Duration.ofDays(1))) {
                Instant b = a.plus(Duration.ofDays(1)).isAfter(to) ? to : a.plus(Duration.ofDays(1));
                for (Map.Entry<String, List<SignalPointRow>> e : store.loadAll(a, b).entrySet()) {
                    for (SignalPointRow r : e.getValue()) {
                        w.signal(r.entityKey(), r.signal(), r.ts(), r.value());
                        points++;
                    }
                }
            }
            StringBuilder ne = new StringBuilder("source,detector,entity,signal,start,end,score\n");
            for (SourceEvent e : events.findOverlappingAny(List.of(SourceEvent.NATIVE_IODA), from, to)) {
                ne.append(e.getSource()).append(',').append(e.getDetector()).append(',').append(e.getEntityKey()).append(',')
                        .append(e.getSignal()).append(',').append(e.getStart().getEpochSecond()).append(',')
                        .append(e.getEnd().getEpochSecond()).append(',').append(e.getScore() == null ? 0 : e.getScore()).append('\n');
            }
            w.file("native_events.csv", ne.toString());
            StringBuilder pr = new StringBuilder("id,asn,region,lat,lon,status\n");
            for (Probe p : probes.findAll()) {
                pr.append(p.getId()).append(',').append(p.getAsn() == null ? "" : p.getAsn()).append(',')
                        .append(p.getRegionKey() == null ? "" : p.getRegionKey()).append(',')
                        .append(p.getLat() == null ? "" : p.getLat()).append(',').append(p.getLon() == null ? "" : p.getLon()).append(',')
                        .append(p.getStatus()).append('\n');
            }
            w.file("probes.csv", pr.toString());
            StringBuilder pe = new StringBuilder("probe_id,ts,connected\n");
            for (ProbeStatusEvent e : statusEvents.findByTsBetweenOrderByTs(Instant.EPOCH, to)) {
                pe.append(e.getProbeId()).append(',').append(e.getTs().getEpochSecond()).append(',').append(e.isConnected() ? 1 : 0).append('\n');
            }
            w.file("probe_events.csv", pe.toString());
            w.meta(dir.getFileName().toString(), from, to, props.getGrid());
        } catch (IOException e) {
            throw new UncheckedIOException("Snapshot export failed", e);
        }
        log.info("Snapshot {}: {} signal points, period {} – {}", dir, points, from, to);
        return dir;
    }
}
