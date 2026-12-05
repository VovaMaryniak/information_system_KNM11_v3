package ua.knm.netpulse.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.normalizer.ProviderDirectory;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Колектор RIPEstat Data API (без ключа; параметр {@code sourceapp} ідентифікує застосунок).
 * Для кожного провайдера:
 * <ul>
 *   <li>{@code as-overview} — офіційна назва власника ASN (кешується);</li>
 *   <li>{@code routing-history} — часові лінії видимості префіксів (гранулярність 8 год) →
 *       сигнали {@code ripe.prefixes} і {@code ripe.visibility};</li>
 *   <li>{@code routing-status} — поточна видимість (доповнює кінець ряду);</li>
 *   <li>{@code bgp-update-activity} — кількість BGP-оновлень за 10 хв → {@code ripe.updates}.</li>
 * </ul>
 * Довідник {@code country-resource-list} (ASN і префікси України) кешується на добу.
 */
@Component
public class RipeStatCollector implements SignalCollector {

    private static final Logger log = LoggerFactory.getLogger(RipeStatCollector.class);
    private static final int HISTORY_STEP = 3600;

    private final NetPulseProperties props;
    private final ApiHttpClient http;
    private final ProviderDirectory providers;
    private final EntityRegistry registry;
    private final Map<String, Object> countryResources = new ConcurrentHashMap<>();
    private Instant countryResourcesAt;

    public RipeStatCollector(NetPulseProperties props, ObjectMapper mapper, ProviderDirectory providers, EntityRegistry registry) {
        this.props = props;
        this.http = new ApiHttpClient("ripestat", props.getRipestat(), mapper);
        this.providers = providers;
        this.registry = registry;
    }

    @Override
    public String name() {
        return "ripestat";
    }

    @Override
    public Source source() {
        return Source.RIPESTAT;
    }

    private String q(String call, String params) {
        return "/" + call + "/data.json?" + params + "&sourceapp=" + props.getRipestat().getSourceApp();
    }

    /** Початок вікна для bgp-update-activity: не глибше за {@code updatesHistoryDays} від кінця. */
    Instant updatesFrom(Instant from, Instant to) {
        Instant limit = to.minus(Duration.ofDays(props.getRipestat().getUpdatesHistoryDays()));
        return from.isBefore(limit) ? limit : from;
    }

    @Override
    public CollectedBatch collect(Instant from, Instant to, boolean backfill) {
        CollectedBatch batch = new CollectedBatch(name());
        refreshCountryResources(batch);
        for (int asn : providers.asns()) {
            String key = ProviderDirectory.key(asn);
            try {
                if (providers.holder(asn).isEmpty()) {
                    String holder = parseHolder(http.getJson(q("as-overview", "resource=AS" + asn)));
                    if (holder != null) {
                        registry.setHolder(asn, holder);
                    }
                }
                JsonNode hist = http.getJson(q("routing-history", "resource=AS" + asn + "&min_peers="
                        + props.getRipestat().getMinPeers() + "&starttime=" + from.getEpochSecond() + "&endtime=" + to.getEpochSecond()));
                batch.observations().addAll(parseRoutingHistory(hist, key, from, to, props.getRipestat().getMinPeers()));
                if (!backfill) {
                    batch.observations().addAll(parseRoutingStatus(http.getJson(q("routing-status", "resource=AS" + asn)), key));
                }
            } catch (RuntimeException e) {
                batch.warnings().add("routing AS" + asn + ": " + e.getMessage());
                log.warn("RIPEstat routing AS{} failed: {}", asn, e.getMessage());
            }
            Duration chunk = props.getRipestat().getUpdatesChunk();
            Instant updatesFrom = updatesFrom(from, to);
            for (Instant a = updatesFrom; a.isBefore(to); a = a.plus(chunk)) {
                Instant b = a.plus(chunk).isAfter(to) ? to : a.plus(chunk);
                try {
                    JsonNode upd = http.getJson(q("bgp-update-activity", "resource=AS" + asn + "&starttime=" + a.getEpochSecond()
                            + "&endtime=" + b.getEpochSecond() + "&max_samples=1000"));
                    batch.observations().addAll(parseUpdates(upd, key));
                } catch (RuntimeException e) {
                    batch.warnings().add("updates AS" + asn + ": " + e.getMessage());
                    log.warn("RIPEstat updates AS{} failed: {}", asn, e.getMessage());
                }
            }
        }
        batch.addRequests(http.drainRequestCount());
        return batch;
    }

    private void refreshCountryResources(CollectedBatch batch) {
        if (countryResourcesAt != null && countryResourcesAt.isAfter(Instant.now().minus(Duration.ofDays(1)))) {
            return;
        }
        try {
            JsonNode r = http.getJson(q("country-resource-list", "resource=" + props.getCountry() + "&v4_format=prefix"));
            JsonNode res = r.path("data").path("resources");
            countryResources.put("asn", res.path("asn").size());
            countryResources.put("ipv4", res.path("ipv4").size());
            countryResources.put("ipv6", res.path("ipv6").size());
            countryResources.put("queryTime", r.path("data").path("query_time").asText());
            countryResourcesAt = Instant.now();
        } catch (RuntimeException e) {
            batch.warnings().add("country-resource-list: " + e.getMessage());
            log.warn("RIPEstat country-resource-list failed: {}", e.getMessage());
        }
    }

    /** @return кешована статистика ресурсів країни (кількість ASN і префіксів) */
    public Map<String, Object> countryResources() {
        return Map.copyOf(countryResources);
    }

    static String parseHolder(JsonNode root) {
        String h = root.path("data").path("holder").asText(null);
        return h == null || h.isBlank() ? null : h;
    }

    private static Instant ripeTime(String s) {
        return LocalDateTime.parse(s).toInstant(ZoneOffset.UTC);
    }

    /**
     * Перетворює часові лінії префіксів (routing-history) на погодинні ряди: кількість
     * видимих префіксів і середня частка full-feed пірів RIS, що їх бачать.
     *
     * @return спостереження з кроком 1 год
     */
    static List<RawObservation> parseRoutingHistory(JsonNode root, String key, Instant from, Instant to, int minPeers) {
        JsonNode data = root.path("data");
        double maxV4 = data.path("latest_max_ff_peers").path("v4").asDouble(1);
        double maxV6 = data.path("latest_max_ff_peers").path("v6").asDouble(1);
        record Span(long start, long end, double ratio) {
        }
        List<Span> spans = new ArrayList<>();
        long dataEnd = Long.MIN_VALUE;
        for (JsonNode origin : data.path("by_origin")) {
            for (JsonNode p : origin.path("prefixes")) {
                boolean v6 = p.path("prefix").asText().contains(":");
                for (JsonNode t : p.path("timelines")) {
                    double peers = t.path("full_peers_seeing").asDouble();
                    if (peers < minPeers) {
                        continue;
                    }
                    long s = ripeTime(t.path("starttime").asText()).getEpochSecond();
                    long e = ripeTime(t.path("endtime").asText()).getEpochSecond();
                    spans.add(new Span(s, e, Math.min(1.0, peers / (v6 ? maxV6 : maxV4))));
                    dataEnd = Math.max(dataEnd, e);
                }
            }
        }
        List<RawObservation> out = new ArrayList<>();
        if (spans.isEmpty()) {
            return out;
        }
        long start = from.getEpochSecond() - Math.floorMod(from.getEpochSecond(), HISTORY_STEP);
        long end = Math.min(to.getEpochSecond(), dataEnd);
        for (long t = start; t <= end; t += HISTORY_STEP) {
            int count = 0;
            double sum = 0;
            for (Span s : spans) {
                if (s.start() <= t && t <= s.end()) {
                    count++;
                    sum += s.ratio();
                }
            }
            Instant ts = Instant.ofEpochSecond(t);
            out.add(new RawObservation(key, SignalType.RIPE_PREFIXES.key(), ts, count, HISTORY_STEP));
            out.add(new RawObservation(key, SignalType.RIPE_VISIBILITY.key(), ts, count == 0 ? 0 : sum / count, HISTORY_STEP));
        }
        return out;
    }

    /**
     * Поточна видимість з routing-status (IPv4).
     *
     * @return одне спостереження видимості на момент query_time
     */
    static List<RawObservation> parseRoutingStatus(JsonNode root, String key) {
        JsonNode d = root.path("data");
        JsonNode v4 = d.path("visibility").path("v4");
        double total = v4.path("total_ris_peers").asDouble(0);
        if (total <= 0 || d.path("query_time").isMissingNode()) {
            return List.of();
        }
        Instant ts = ripeTime(d.path("query_time").asText());
        return List.of(new RawObservation(key, SignalType.RIPE_VISIBILITY.key(), ts,
                v4.path("ris_peers_seeing").asDouble() / total, HISTORY_STEP));
    }

    /**
     * Розбирає bgp-update-activity: сума анонсів і відкликань за інтервал вибірки.
     *
     * @return спостереження з кроком вибірки RIPEstat
     */
    static List<RawObservation> parseUpdates(JsonNode root, String key) {
        JsonNode d = root.path("data");
        int step = (int) d.path("sampling_period").asDouble(600);
        List<RawObservation> out = new ArrayList<>();
        for (JsonNode u : d.path("updates")) {
            double v = u.path("announcements").asDouble(0) + u.path("withdrawals").asDouble(0);
            out.add(new RawObservation(key, SignalType.RIPE_UPDATES.key(), ripeTime(u.path("starttime").asText()), v, step));
        }
        return out;
    }
}
