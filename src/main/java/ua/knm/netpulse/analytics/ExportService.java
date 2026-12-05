package ua.knm.netpulse.analytics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.normalizer.EntityRegistry;

import java.util.List;
import java.util.Locale;

/**
 * Експорт узгоджених подій у CSV і GeoJSON (точка — центроїд області; для країни
 * і провайдерів — центроїд України).
 */
@Service
public class ExportService {

    private static final double[] UA_CENTER = {31.17, 48.38};

    private final EntityRegistry registry;
    private final ObjectMapper mapper;

    public ExportService(EntityRegistry registry, ObjectMapper mapper) {
        this.registry = registry;
        this.mapper = mapper;
    }

    /**
     * @param events події
     * @return CSV (UTF-8, роздільник «,»)
     */
    public String toCsv(List<OutageEvent> events) {
        StringBuilder sb = new StringBuilder(
                "id,entity_key,entity_name,start_utc,end_utc,duration_min,depth,confidence,sources,signals,first_source,probes_offline,detector,fusion\n");
        for (OutageEvent o : events) {
            sb.append(o.getId()).append(',')
                    .append(o.getEntityKey()).append(',')
                    .append(csv(registry.displayName(o.getEntityKey()))).append(',')
                    .append(o.getStart()).append(',')
                    .append(o.getEnd()).append(',')
                    .append(o.durationMinutes()).append(',')
                    .append(String.format(Locale.ROOT, "%.3f,%.3f", o.getDepth(), o.getConfidence())).append(',')
                    .append(o.getSourceCount()).append(',')
                    .append(o.getSignalCount()).append(',')
                    .append(o.getFirstSource()).append(',')
                    .append(o.getProbesOffline()).append(',')
                    .append(o.getDetector()).append(',')
                    .append(o.getFusion()).append('\n');
        }
        return sb.toString();
    }

    private static String csv(String s) {
        if (s == null) {
            return "";
        }
        return s.contains(",") || s.contains("\"") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    /**
     * @param events події
     * @return GeoJSON FeatureCollection
     */
    public String toGeoJson(List<OutageEvent> events) {
        ObjectNode fc = mapper.createObjectNode();
        fc.put("type", "FeatureCollection");
        ArrayNode features = fc.putArray("features");
        for (OutageEvent o : events) {
            ObjectNode f = features.addObject();
            f.put("type", "Feature");
            MonitoredEntity e = registry.get(o.getEntityKey()).orElse(null);
            ObjectNode g = f.putObject("geometry");
            g.put("type", "Point");
            ArrayNode c = g.putArray("coordinates");
            if (e != null && e.getLat() != null) {
                c.add(e.getLon()).add(e.getLat());
            } else {
                c.add(UA_CENTER[0]).add(UA_CENTER[1]);
            }
            ObjectNode p = f.putObject("properties");
            p.put("id", o.getId());
            p.put("entity", o.getEntityKey());
            p.put("name", registry.displayName(o.getEntityKey()));
            p.put("start", o.getStart().toString());
            p.put("end", o.getEnd().toString());
            p.put("durationMin", o.durationMinutes());
            p.put("depth", o.getDepth());
            p.put("confidence", o.getConfidence());
            p.put("sources", o.getSourceCount());
            p.put("firstSource", String.valueOf(o.getFirstSource()));
            p.put("probesOffline", o.getProbesOffline());
            p.put("detector", o.getDetector());
            p.put("fusion", o.getFusion());
        }
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(fc);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("GeoJSON serialization failed", ex);
        }
    }
}
