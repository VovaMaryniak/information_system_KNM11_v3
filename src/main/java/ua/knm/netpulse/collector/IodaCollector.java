package ua.knm.netpulse.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.collector.dto.SourceEventDraft;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.domain.SourceEvent;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.normalizer.ProviderDirectory;
import ua.knm.netpulse.normalizer.RegionDirectory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Колектор IODA (Georgia Tech): сирі сигнали BGP, Active Probing, Telescope і Google
 * Transparency Report для країни, областей та ASN, а також події й алерти IODA.
 * <p>
 * Endpoint-и (v2, без ключа): {@code /entities/query}, {@code /signals/raw/{type}/{code}},
 * {@code /outages/events}, {@code /outages/alerts}.
 */
@Component
public class IodaCollector implements SignalCollector {

    private static final Logger log = LoggerFactory.getLogger(IodaCollector.class);
    /** Тип події для інтервалів, побудованих з алертів IODA. */
    public static final String ALERT_DETECTOR = "ioda-alert";

    /** Відповідність datasource IODA → сигнал системи. */
    static final Map<String, SignalType> DATASOURCES = Map.of(
            "bgp", SignalType.IODA_BGP,
            "ping-slash24", SignalType.IODA_ACTIVE,
            "merit-nt", SignalType.IODA_TELESCOPE,
            "gtr", SignalType.IODA_GTR);

    private final NetPulseProperties props;
    private final ApiHttpClient http;
    private final RegionDirectory regions;
    private final ProviderDirectory providers;
    private final EntityRegistry registry;
    /** Кеш: код області IODA → ISO-код. */
    private final Map<String, String> regionCodes = new LinkedHashMap<>();

    public IodaCollector(NetPulseProperties props, ObjectMapper mapper, RegionDirectory regions,
                         ProviderDirectory providers, EntityRegistry registry) {
        this.props = props;
        this.http = new ApiHttpClient("ioda", props.getIoda(), mapper);
        this.regions = regions;
        this.providers = providers;
        this.registry = registry;
    }

    @Override
    public String name() {
        return "ioda";
    }

    @Override
    public Source source() {
        return Source.IODA;
    }

    @Override
    public CollectedBatch collect(Instant from, Instant to, boolean backfill) {
        CollectedBatch batch = new CollectedBatch(name());
        Map<String, String> targets = targets(batch); // canonical key -> "type/code"
        Duration chunk = props.getIoda().getChunk();
        for (Map.Entry<String, String> t : targets.entrySet()) {
            for (Instant a = from; a.isBefore(to); a = a.plus(chunk)) {
                Instant b = a.plus(chunk).isAfter(to) ? to : a.plus(chunk);
                try {
                    JsonNode root = http.getJson("/signals/raw/" + t.getValue()
                            + "?from=" + a.getEpochSecond() + "&until=" + b.getEpochSecond());
                    batch.observations().addAll(parseSignals(root, t.getKey()));
                } catch (RuntimeException e) {
                    batch.warnings().add("signals " + t.getValue() + ": " + e.getMessage());
                    log.warn("IODA signals {} failed: {}", t.getValue(), e.getMessage());
                }
            }
        }
        collectEvents(batch, from, to);
        batch.addRequests(http.drainRequestCount());
        return batch;
    }

    private Map<String, String> targets(CollectedBatch batch) {
        Map<String, String> t = new LinkedHashMap<>();
        String country = props.getCountry();
        t.put(country, "country/" + country);
        if (props.getIoda().isRegions()) {
            try {
                ensureRegionCodes();
            } catch (RuntimeException e) {
                batch.warnings().add("region lookup: " + e.getMessage());
                log.warn("IODA region lookup failed: {}", e.getMessage());
            }
            regionCodes.forEach((code, iso) -> t.put(iso, "region/" + code));
        }
        for (int asn : providers.asns()) {
            t.put(ProviderDirectory.key(asn), "asn/" + asn);
        }
        return t;
    }

    /** Завантажує (один раз) відповідність кодів областей IODA → ISO 3166-2:UA. */
    synchronized void ensureRegionCodes() {
        if (!regionCodes.isEmpty()) {
            return;
        }
        JsonNode root = http.getJson("/entities/query?entityType=region&relatedTo=country/" + props.getCountry());
        regionCodes.putAll(parseRegionEntities(root, regions));
        regionCodes.forEach((code, iso) -> registry.setIodaCode(iso, code));
        log.info("IODA: mapped {} regions to ISO codes", regionCodes.size());
    }

    /**
     * Розбирає відповідь {@code /entities/query} і нормалізує назви областей.
     *
     * @return код IODA → ISO-код (нерозпізнані, напр. «Unknown Region», пропускаються)
     */
    static Map<String, String> parseRegionEntities(JsonNode root, RegionDirectory regions) {
        Map<String, String> out = new LinkedHashMap<>();
        for (JsonNode e : root.path("data")) {
            String code = e.path("code").asText();
            Optional<String> iso = regions.resolveName(e.path("name").asText());
            iso.ifPresent(i -> out.put(code, i));
            if (iso.isEmpty()) {
                log.debug("IODA region '{}' ({}) not mapped", e.path("name").asText(), code);
            }
        }
        return out;
    }

    /**
     * Розбирає відповідь {@code /signals/raw}.
     *
     * @param root      JSON
     * @param entityKey канонічний ключ сутності
     * @return сирі спостереження
     */
    static List<RawObservation> parseSignals(JsonNode root, String entityKey) {
        List<RawObservation> out = new ArrayList<>();
        JsonNode groups = root.path("data");
        for (JsonNode group : groups) {
            for (JsonNode s : group) {
                SignalType st = DATASOURCES.get(s.path("datasource").asText());
                if (st == null) {
                    continue;
                }
                if (st == SignalType.IODA_GTR && !"WEB_SEARCH".equals(s.path("subtype").asText())) {
                    continue;
                }
                long start = s.path("from").asLong();
                int step = s.path("step").asInt(300);
                JsonNode values = s.path("values");
                for (int i = 0; i < values.size(); i++) {
                    JsonNode v = values.get(i);
                    if (v != null && v.isNumber()) {
                        out.add(new RawObservation(entityKey, st.key(), Instant.ofEpochSecond(start + (long) i * step),
                                v.asDouble(), step));
                    }
                }
            }
        }
        return out;
    }

    private void collectEvents(CollectedBatch batch, Instant from, Instant to) {
        String c = props.getCountry();
        long f = from.getEpochSecond();
        long u = to.getEpochSecond();
        List<String> queries = new ArrayList<>();
        queries.add("entityType=country&entityCode=" + c);
        if (props.getIoda().isRegions()) {
            queries.add("entityType=region&relatedTo=country/" + c);
        }
        for (int asn : providers.asns()) {
            queries.add("entityType=asn&entityCode=" + asn);
        }
        for (String q : queries) {
            try {
                JsonNode root = http.getJson("/outages/events?from=" + f + "&until=" + u + "&" + q + "&limit=2000");
                batch.events().addAll(parseEvents(root, c, regionCodes));
            } catch (RuntimeException e) {
                batch.warnings().add("events " + q + ": " + e.getMessage());
                log.warn("IODA events {} failed: {}", q, e.getMessage());
            }
        }
        try {
            JsonNode root = http.getJson("/outages/alerts?from=" + f + "&until=" + u + "&entityType=country&entityCode=" + c
                    + "&limit=2000");
            batch.events().addAll(parseAlerts(root, c, to));
        } catch (RuntimeException e) {
            batch.warnings().add("alerts: " + e.getMessage());
            log.warn("IODA alerts failed: {}", e.getMessage());
        }
    }

    /**
     * Розбирає {@code /outages/events}: location виду {@code region/4377}, {@code asn/15895}, {@code country/UA}.
     *
     * @return нативні події IODA з канонічними ключами
     */
    static List<SourceEventDraft> parseEvents(JsonNode root, String country, Map<String, String> regionCodes) {
        List<SourceEventDraft> out = new ArrayList<>();
        for (JsonNode e : root.path("data")) {
            String[] loc = e.path("location").asText().split("/");
            if (loc.length != 2) {
                continue;
            }
            String key = switch (loc[0]) {
                case "country" -> loc[1].equals(country) ? country : null;
                case "region" -> regionCodes.get(loc[1]);
                case "asn" -> "AS" + loc[1];
                default -> null;
            };
            SignalType st = DATASOURCES.get(e.path("datasource").asText());
            if (key == null || st == null) {
                continue;
            }
            Instant start = Instant.ofEpochSecond(e.path("start").asLong());
            Instant end = start.plusSeconds(Math.max(e.path("duration").asLong(), 300));
            out.add(new SourceEventDraft(key, st.key(), start, end, e.path("score").asDouble(), SourceEvent.NATIVE_IODA));
        }
        return out;
    }

    /**
     * Перетворює алерти IODA (переходи critical → normal) на інтервали.
     *
     * @param root    JSON {@code /outages/alerts}
     * @param country код країни
     * @param to      кінець вікна (для незавершених алертів)
     * @return інтервали алертів
     */
    static List<SourceEventDraft> parseAlerts(JsonNode root, String country, Instant to) {
        List<SourceEventDraft> out = new ArrayList<>();
        Map<String, Instant> open = new HashMap<>();
        Map<String, Double> drop = new HashMap<>();
        for (JsonNode a : root.path("data")) {
            SignalType st = DATASOURCES.get(a.path("datasource").asText());
            if (st == null) {
                continue;
            }
            Instant t = Instant.ofEpochSecond(a.path("time").asLong());
            String level = a.path("level").asText();
            if (!"normal".equals(level)) {
                open.putIfAbsent(st.key(), t);
                double hist = a.path("historyValue").asDouble(0);
                double val = a.path("value").asDouble(0);
                if (hist > 0) {
                    drop.merge(st.key(), 1 - val / hist, Math::max);
                }
            } else if (open.containsKey(st.key())) {
                out.add(new SourceEventDraft(country, st.key(), open.remove(st.key()), t,
                        drop.getOrDefault(st.key(), 0.0), ALERT_DETECTOR));
            }
        }
        open.forEach((sig, start) -> out.add(new SourceEventDraft(country, sig, start, to, drop.getOrDefault(sig, 0.0), ALERT_DETECTOR)));
        return out;
    }
}
