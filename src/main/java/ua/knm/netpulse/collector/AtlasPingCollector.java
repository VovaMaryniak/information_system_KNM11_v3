package ua.knm.netpulse.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.repository.ProbeRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Колектор результатів вбудованого публічного вимірювання RIPE Atlas (за замовчуванням
 * #1001 — ping до k.root-servers.net по IPv4, кожні 240 с) для українських зондів.
 * Повертає затримку і втрати на рівні зонда ({@code probe:ID}); агрегація до областей
 * і провайдерів виконується в нормалізаторі.
 */
@Component
public class AtlasPingCollector implements SignalCollector {

    private static final Logger log = LoggerFactory.getLogger(AtlasPingCollector.class);

    private final NetPulseProperties props;
    private final ApiHttpClient http;
    private final ProbeRepository probes;

    public AtlasPingCollector(NetPulseProperties props, ObjectMapper mapper, ProbeRepository probes) {
        this.props = props;
        this.http = new ApiHttpClient("atlas-ping", props.getAtlas(), mapper);
        this.probes = probes;
    }

    @Override
    public String name() {
        return "atlas-ping";
    }

    @Override
    public Source source() {
        return Source.ATLAS;
    }

    @Override
    public int maxHistoryDays(int historyDays) {
        return Math.min(historyDays, props.getAtlas().getPingHistoryDays());
    }

    @Override
    public CollectedBatch collect(Instant from, Instant to, boolean backfill) {
        CollectedBatch batch = new CollectedBatch(name());
        List<Long> ids = probes.findAll().stream()
                .filter(p -> p.getLastConnected() != null && !p.getLastConnected().isBefore(from))
                .map(Probe::getId).sorted().toList();
        if (ids.isEmpty()) {
            batch.warnings().add("no active probes known yet (run the 'atlas' collector first)");
            return batch;
        }
        int bs = props.getAtlas().getProbeBatch();
        Duration chunk = props.getAtlas().getPingChunk();
        for (int i = 0; i < ids.size(); i += bs) {
            String list = ids.subList(i, Math.min(ids.size(), i + bs)).stream().map(String::valueOf)
                    .collect(Collectors.joining(","));
            for (Instant a = from; a.isBefore(to); a = a.plus(chunk)) {
                Instant b = a.plus(chunk).isAfter(to) ? to : a.plus(chunk);
                try {
                    JsonNode root = http.getJson("/measurements/" + props.getAtlas().getPingMsm() + "/results/?probe_ids=" + list
                            + "&start=" + a.getEpochSecond() + "&stop=" + b.getEpochSecond() + "&format=json");
                    batch.observations().addAll(parsePingResults(root));
                } catch (RuntimeException e) {
                    batch.warnings().add("ping results: " + e.getMessage());
                    log.warn("Atlas ping results failed: {}", e.getMessage());
                }
            }
        }
        batch.addRequests(http.drainRequestCount());
        return batch;
    }

    /**
     * Розбирає результати ping: середня RTT (якщо є відповіді) і частка втрат, %.
     *
     * @param root масив результатів
     * @return спостереження на рівні зонда
     */
    static List<RawObservation> parsePingResults(JsonNode root) {
        List<RawObservation> out = new ArrayList<>();
        for (JsonNode r : root) {
            int sent = r.path("sent").asInt(0);
            if (sent <= 0) {
                continue;
            }
            int rcvd = r.path("rcvd").asInt(0);
            Instant ts = Instant.ofEpochSecond(r.path("timestamp").asLong());
            String key = "probe:" + r.path("prb_id").asLong();
            int step = r.path("step").asInt(240);
            out.add(new RawObservation(key, SignalType.ATLAS_LOSS.key(), ts, 100.0 * (sent - rcvd) / sent, step));
            double avg = r.path("avg").asDouble(-1);
            if (rcvd > 0 && avg > 0) {
                out.add(new RawObservation(key, SignalType.ATLAS_RTT.key(), ts, avg, step));
            }
        }
        return out;
    }
}
