package ua.knm.netpulse.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.collector.dto.ProbeInfo;
import ua.knm.netpulse.collector.dto.ProbeStatusChange;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.domain.Source;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Колектор статусів зондів RIPE Atlas (публічні дані, без ключа):
 * <ul>
 *   <li>{@code GET /probes/?country_code=UA} — усі зонди країни з координатами, ASN і статусом;</li>
 *   <li>{@code GET /measurements/7000/results/} — вбудоване вимірювання з історією
 *       підключень/відключень зондів (connect/disconnect).</li>
 * </ul>
 * Частка онлайн-зондів по області/провайдеру будується з цих подій у нормалізаторі.
 */
@Component
public class AtlasCollector implements SignalCollector {

    private static final Logger log = LoggerFactory.getLogger(AtlasCollector.class);
    private static final int PAGE_SIZE = 500;
    private static final int ID_BATCH = 50;
    private static final Duration LOG_CHUNK = Duration.ofDays(30);

    private final NetPulseProperties props;
    private final ApiHttpClient http;

    public AtlasCollector(NetPulseProperties props, ObjectMapper mapper) {
        this.props = props;
        this.http = new ApiHttpClient("atlas", props.getAtlas(), mapper);
    }

    @Override
    public String name() {
        return "atlas";
    }

    @Override
    public Source source() {
        return Source.ATLAS;
    }

    @Override
    public CollectedBatch collect(Instant from, Instant to, boolean backfill) {
        CollectedBatch batch = new CollectedBatch(name());
        List<ProbeInfo> probes = fetchProbes();
        batch.probes().addAll(probes);
        batch.statusChanges().addAll(snapshotChanges(probes));

        List<Long> relevant = probes.stream()
                .filter(p -> p.lastConnected() != null && !p.lastConnected().isBefore(from.minus(Duration.ofDays(1))))
                .map(ProbeInfo::id).toList();
        for (int i = 0; i < relevant.size(); i += ID_BATCH) {
            String ids = relevant.subList(i, Math.min(relevant.size(), i + ID_BATCH)).stream()
                    .map(String::valueOf).collect(Collectors.joining(","));
            for (Instant a = from; a.isBefore(to); a = a.plus(LOG_CHUNK)) {
                Instant b = a.plus(LOG_CHUNK).isAfter(to) ? to : a.plus(LOG_CHUNK);
                try {
                    JsonNode root = http.getJson("/measurements/" + props.getAtlas().getConnectionMsm() + "/results/?probe_ids="
                            + ids + "&start=" + a.getEpochSecond() + "&stop=" + b.getEpochSecond() + "&format=json");
                    batch.statusChanges().addAll(parseConnectionLog(root));
                } catch (RuntimeException e) {
                    batch.warnings().add("connection log: " + e.getMessage());
                    log.warn("Atlas connection log failed: {}", e.getMessage());
                }
            }
        }
        batch.addRequests(http.drainRequestCount());
        return batch;
    }

    private List<ProbeInfo> fetchProbes() {
        List<ProbeInfo> out = new ArrayList<>();
        for (int page = 1; page < 50; page++) {
            JsonNode root = http.getJson("/probes/?country_code=" + props.getCountry() + "&page_size=" + PAGE_SIZE + "&page=" + page);
            out.addAll(parseProbes(root));
            if (root.path("next").isNull() || root.path("next").isMissingNode() || root.path("next").asText().isEmpty()) {
                break;
            }
        }
        log.info("Atlas: {} probes in {}", out.size(), props.getCountry());
        return out;
    }

    /**
     * Розбирає сторінку {@code /probes/}.
     *
     * @param root JSON
     * @return зонди
     */
    static List<ProbeInfo> parseProbes(JsonNode root) {
        List<ProbeInfo> out = new ArrayList<>();
        for (JsonNode p : root.path("results")) {
            JsonNode coords = p.path("geometry").path("coordinates");
            Double lon = coords.isArray() && coords.size() == 2 ? coords.get(0).asDouble() : null;
            Double lat = coords.isArray() && coords.size() == 2 ? coords.get(1).asDouble() : null;
            Integer asn = null;
            if (p.path("asn_v4").isNumber()) {
                asn = p.path("asn_v4").asInt();
            } else if (p.path("asn_v6").isNumber()) {
                asn = p.path("asn_v6").asInt();
            }
            out.add(new ProbeInfo(p.path("id").asLong(), asn, lat, lon,
                    p.path("status").path("name").asText(),
                    epoch(p.path("status_since")),
                    epoch(p.path("last_connected")),
                    p.path("description").asText(null),
                    p.path("is_anchor").asBoolean(false)));
        }
        return out;
    }

    private static Instant epoch(JsonNode n) {
        return n.isNumber() ? Instant.ofEpochSecond(n.asLong()) : null;
    }

    /**
     * Знімок статусу: момент останньої зміни стану ({@code status_since}) для зондів
     * у стані Connected/Disconnected — доповнює журнал підключень.
     */
    static List<ProbeStatusChange> snapshotChanges(List<ProbeInfo> probes) {
        List<ProbeStatusChange> out = new ArrayList<>();
        for (ProbeInfo p : probes) {
            if (p.statusSince() == null) {
                continue;
            }
            if ("Connected".equals(p.status())) {
                out.add(new ProbeStatusChange(p.id(), p.statusSince(), true, ProbeStatusEvent.ORIGIN_SNAPSHOT));
            } else if ("Disconnected".equals(p.status())) {
                out.add(new ProbeStatusChange(p.id(), p.statusSince(), false, ProbeStatusEvent.ORIGIN_SNAPSHOT));
            }
        }
        return out;
    }

    /**
     * Розбирає результати вимірювання 7000 (події connect/disconnect).
     *
     * @param root масив результатів
     * @return зміни стану
     */
    static List<ProbeStatusChange> parseConnectionLog(JsonNode root) {
        List<ProbeStatusChange> out = new ArrayList<>();
        for (JsonNode r : root) {
            String ev = r.path("event").asText();
            if (!"connect".equals(ev) && !"disconnect".equals(ev)) {
                continue;
            }
            out.add(new ProbeStatusChange(r.path("prb_id").asLong(), Instant.ofEpochSecond(r.path("timestamp").asLong()),
                    "connect".equals(ev), ProbeStatusEvent.ORIGIN_CONNECTION_LOG));
        }
        return out;
    }
}
