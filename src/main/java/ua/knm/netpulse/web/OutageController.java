package ua.knm.netpulse.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ua.knm.netpulse.analytics.ExportService;
import ua.knm.netpulse.analytics.NetworkViewService;
import ua.knm.netpulse.analytics.OutageAnalyticsService;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.web.dto.Dtos;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Узгоджені події відключення та їх експорт.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Outages", description = "Узгоджені події відключення")
public class OutageController {

    private final OutageAnalyticsService analytics;
    private final NetworkViewService view;
    private final ExportService export;
    private final EntityRegistry registry;
    private final MethodSelector methods;

    public OutageController(OutageAnalyticsService analytics, NetworkViewService view, ExportService export,
                            EntityRegistry registry, MethodSelector methods) {
        this.analytics = analytics;
        this.view = view;
        this.export = export;
        this.registry = registry;
        this.methods = methods;
    }

    /**
     * Пошук подій за фільтрами.
     *
     * @return події
     */
    List<OutageEvent> find(String from, String to, String region, Integer asn, Double minConfidence, String detector, String fusion) {
        return find(from, to, region, asn, null, minConfidence, detector, fusion);
    }

    /**
     * Пошук подій за фільтрами, зокрема за довільним ключем сутності ({@code UA}, {@code UA-63}, {@code AS15895}).
     *
     * @return події
     */
    List<OutageEvent> find(String from, String to, String region, Integer asn, String entity, Double minConfidence,
                           String detector, String fusion) {
        Instant t = TimeParams.parse(to, Instant.now());
        Instant f = TimeParams.parse(from, t.minus(Duration.ofDays(30)));
        double mc = minConfidence == null ? 0 : minConfidence;
        if (mc < 0 || mc > 1) {
            throw new IllegalArgumentException("minConfidence must be in [0, 1]");
        }
        return analytics.events(methods.detector(detector), methods.fusion(fusion), f, t, mc).stream()
                .filter(o -> region == null || region.isBlank() || region.equalsIgnoreCase(o.getEntityKey()))
                .filter(o -> asn == null || ("AS" + asn).equals(o.getEntityKey()))
                .filter(o -> entity == null || entity.isBlank() || entity.equalsIgnoreCase(o.getEntityKey()))
                .toList();
    }

    @GetMapping("/outages")
    @Operation(summary = "Події відключення з фільтрами (період, область, ASN, сутність, мінімальна достовірність, метод). "
            + "Крім сирих полів, кожна подія має людські: statusLabel, confidenceLabel, durationText, whenText, summaryText")
    public List<Dtos.OutageDto> outages(@RequestParam(required = false) String from,
                                        @RequestParam(required = false) String to,
                                        @RequestParam(required = false) String region,
                                        @RequestParam(required = false) Integer asn,
                                        @RequestParam(required = false) String entity,
                                        @RequestParam(required = false) Double minConfidence,
                                        @RequestParam(required = false) String detector,
                                        @RequestParam(required = false) String fusion) {
        Instant latest = view.latestData();
        return find(from, to, region, asn, entity, minConfidence, detector, fusion).stream()
                .map(o -> view.outageDto(o, latest)).toList();
    }

    @GetMapping("/outages/{id}")
    @Operation(summary = "Деталі події: внески джерел, хто виявив першим, відключені зонди, сигнали")
    public Dtos.OutageDetailDto outage(@PathVariable long id) {
        return view.outage(id);
    }

    @GetMapping(value = "/export.csv", produces = "text/csv")
    @Operation(summary = "Експорт подій у CSV")
    public ResponseEntity<byte[]> csv(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                      @RequestParam(required = false) String region, @RequestParam(required = false) Integer asn,
                                      @RequestParam(required = false) Double minConfidence,
                                      @RequestParam(required = false) String detector, @RequestParam(required = false) String fusion) {
        byte[] body = export.toCsv(find(from, to, region, asn, minConfidence, detector, fusion)).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=outages.csv")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8)).body(body);
    }

    @GetMapping(value = "/export.geojson", produces = "application/geo+json")
    @Operation(summary = "Експорт подій у GeoJSON")
    public ResponseEntity<String> geojson(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                          @RequestParam(required = false) String region, @RequestParam(required = false) Integer asn,
                                          @RequestParam(required = false) Double minConfidence,
                                          @RequestParam(required = false) String detector, @RequestParam(required = false) String fusion) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=outages.geojson")
                .contentType(MediaType.parseMediaType("application/geo+json"))
                .body(export.toGeoJson(find(from, to, region, asn, minConfidence, detector, fusion)));
    }
}
