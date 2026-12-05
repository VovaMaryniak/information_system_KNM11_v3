package ua.knm.netpulse.normalizer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;
import org.locationtech.jts.index.strtree.STRtree;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Довідник областей України (ISO 3166-2:UA): межі з GeoJSON, геопривʼязка точок
 * (point-in-polygon на JTS з індексом STR-tree) і нормалізація назв областей
 * з різних джерел до ISO-кодів.
 */
@Component
public class RegionDirectory {

    /** Ресурс із межами областей. */
    public static final String GEOJSON = "geo/ua-regions.geojson";
    /** Максимальна відстань (у градусах) для привʼязки точки поза полігонами (узбережжя). */
    private static final double SNAP_DEGREES = 0.15;

    /** Область: код, назви і геометрія. */
    public record Region(String iso, String nameUk, String nameEn, Geometry geometry, Point centroid) {
    }

    private final GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 4326);
    private final Map<String, Region> byIso = new LinkedHashMap<>();
    private final Map<String, String> byName = new HashMap<>();
    private final STRtree index = new STRtree();

    public RegionDirectory(ObjectMapper mapper) {
        try (InputStream in = new ClassPathResource(GEOJSON).getInputStream()) {
            load(mapper.readTree(in));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load " + GEOJSON, e);
        }
        addManualAliases();
        index.build();
    }

    private void load(JsonNode root) {
        for (JsonNode f : root.path("features")) {
            JsonNode p = f.path("properties");
            String iso = p.path("iso").asText();
            Geometry g = toGeometry(f.path("geometry"));
            Region r = new Region(iso, p.path("name_uk").asText(), p.path("name_en").asText(), g, g.getInteriorPoint());
            byIso.put(iso, r);
            index.insert(g.getEnvelopeInternal(), r);
            alias(r.nameEn(), iso);
            alias(r.nameUk(), iso);
            alias(iso, iso);
            for (JsonNode a : p.path("aliases")) {
                alias(a.asText(), iso);
            }
        }
    }

    private void addManualAliases() {
        // Назви, що зустрічаються в IODA / NetAcuity та в українських джерелах
        alias("Kiev City", "UA-30");
        alias("Kyiv City", "UA-30");
        alias("Kyiv", "UA-30");
        alias("Київ", "UA-30");
        alias("м. Київ", "UA-30");
        alias("Kiev", "UA-32");
        alias("Kyiv Oblast", "UA-32");
        alias("Київська", "UA-32");
        alias("Odesa", "UA-51");
        alias("Zakarpattia", "UA-21");
        alias("Khmelnytskyi", "UA-68");
        alias("Vinnytsia", "UA-05");
        alias("Zaporizhzhia", "UA-23");
        alias("Dnipro", "UA-12");
        alias("Dnipropetrovsk", "UA-12");
        alias("Mykolaiv", "UA-48");
        alias("Ivano-Frankivsk", "UA-26");
        alias("Lviv", "UA-46");
        alias("Ternopil", "UA-61");
        alias("Luhansk", "UA-09");
        alias("Donetsk", "UA-14");
        alias("Autonomous Republic of Crimea", "UA-43");
        alias("Sevastopol City", "UA-40");
    }

    private void alias(String name, String iso) {
        String n = normalizeName(name);
        if (!n.isEmpty()) {
            byName.put(n, iso);
        }
    }

    /**
     * Нормалізує назву: нижній регістр, без діакритики, апострофів, пробілів і слів
     * «oblast», «область», «region».
     *
     * @param name вихідна назва
     * @return нормалізований ключ
     */
    public static String normalizeName(String name) {
        if (name == null) {
            return "";
        }
        String s = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.toLowerCase(Locale.ROOT)
                .replace("oblast'", "").replace("oblast", "").replace("область", "")
                .replace("region", "").replace("obl.", "");
        return s.replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /**
     * Перетворює назву області з будь-якого джерела на ISO-код.
     *
     * @param name назва (напр. «Kiev City», «L'viv», «Львівська область»)
     * @return ISO-код або порожньо
     */
    public Optional<String> resolveName(String name) {
        return Optional.ofNullable(byName.get(normalizeName(name)));
    }

    /**
     * Визначає область для точки (point-in-polygon). Точки поблизу кордону/узбережжя
     * привʼязуються до найближчої області в межах {@value #SNAP_DEGREES}°.
     *
     * @param lat широта
     * @param lon довгота
     * @return ISO-код або порожньо, якщо точка поза Україною
     */
    public Optional<String> locate(double lat, double lon) {
        Point p = gf.createPoint(new Coordinate(lon, lat));
        @SuppressWarnings("unchecked")
        List<Region> candidates = index.query(p.getEnvelopeInternal());
        for (Region r : candidates) {
            if (r.geometry().covers(p)) {
                return Optional.of(r.iso());
            }
        }
        Region best = null;
        double bestDist = SNAP_DEGREES;
        for (Region r : byIso.values()) {
            double d = r.geometry().distance(p);
            if (d < bestDist) {
                bestDist = d;
                best = r;
            }
        }
        return Optional.ofNullable(best).map(Region::iso);
    }

    /** @return усі області в порядку ISO-кодів */
    public List<Region> regions() {
        return Collections.unmodifiableList(new ArrayList<>(byIso.values()));
    }

    /**
     * @param iso ISO-код
     * @return область
     */
    public Optional<Region> get(String iso) {
        return Optional.ofNullable(byIso.get(iso));
    }

    private Geometry toGeometry(JsonNode g) {
        String type = g.path("type").asText();
        JsonNode coords = g.path("coordinates");
        if ("Polygon".equals(type)) {
            return polygon(coords);
        }
        if ("MultiPolygon".equals(type)) {
            List<Polygon> polys = new ArrayList<>();
            for (JsonNode p : coords) {
                polys.add(polygon(p));
            }
            return gf.createMultiPolygon(polys.toArray(new Polygon[0]));
        }
        throw new IllegalArgumentException("Unsupported geometry type: " + type);
    }

    private Polygon polygon(JsonNode rings) {
        LinearRing shell = ring(rings.get(0));
        LinearRing[] holes = new LinearRing[rings.size() - 1];
        for (int i = 1; i < rings.size(); i++) {
            holes[i - 1] = ring(rings.get(i));
        }
        return gf.createPolygon(shell, holes);
    }

    private LinearRing ring(JsonNode pts) {
        Coordinate[] cs = new Coordinate[pts.size()];
        for (int i = 0; i < pts.size(); i++) {
            cs[i] = new Coordinate(pts.get(i).get(0).asDouble(), pts.get(i).get(1).asDouble());
        }
        if (!cs[0].equals2D(cs[cs.length - 1])) {
            Coordinate[] closed = new Coordinate[cs.length + 1];
            System.arraycopy(cs, 0, closed, 0, cs.length);
            closed[cs.length] = cs[0];
            cs = closed;
        }
        return gf.createLinearRing(cs);
    }
}
