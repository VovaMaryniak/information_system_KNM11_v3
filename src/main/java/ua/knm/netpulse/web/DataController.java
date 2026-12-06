package ua.knm.netpulse.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ua.knm.netpulse.analytics.NetworkViewService;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.ui.HumanFormatter;
import ua.knm.netpulse.normalizer.RegionDirectory;
import ua.knm.netpulse.repository.ProbeRepository;
import ua.knm.netpulse.web.dto.Dtos;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Довідники, зонди, часові ряди і стан мережі на карті.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Data", description = "Сутності, зонди, сигнали, стан мережі")
public class DataController {

    private final ProbeRepository probes;
    private final EntityRegistry registry;
    private final NetworkViewService view;
    private final MethodSelector methods;
    private final HumanFormatter human;

    public DataController(ProbeRepository probes, EntityRegistry registry, NetworkViewService view, MethodSelector methods,
                          HumanFormatter human) {
        this.human = human;
        this.probes = probes;
        this.registry = registry;
        this.view = view;
        this.methods = methods;
    }

    @GetMapping("/entities")
    @Operation(summary = "Довідник об'єктів моніторингу (країна, області ISO 3166-2:UA, провайдери)")
    public List<MonitoredEntity> entities() {
        return registry.all().stream().sorted(Comparator.comparing(MonitoredEntity::getType).thenComparing(MonitoredEntity::getKey)).toList();
    }

    @GetMapping("/signals/catalog")
    @Operation(summary = "Каталог сигналів")
    public List<Map<String, Object>> catalog() {
        return Arrays.stream(SignalType.values()).map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", s.key());
            m.put("source", s.source());
            m.put("label", s.label());
            m.put("name", human.signalName(s.key()));
            m.put("hint", human.signalHint(s.key()));
            m.put("orientation", s.orientation());
            m.put("detectable", s.detectable());
            return m;
        }).toList();
    }

    @GetMapping("/probes")
    @Operation(summary = "Зонди RIPE Atlas з фільтрами за областю, ASN і статусом")
    public List<Dtos.ProbeDto> probes(@RequestParam(required = false) String region,
                                      @RequestParam(required = false) Integer asn,
                                      @RequestParam(required = false) String status) {
        return probes.findAll().stream()
                .filter(p -> region == null || region.equalsIgnoreCase(p.getRegionKey()))
                .filter(p -> asn == null || asn.equals(p.getAsn()))
                .filter(p -> status == null || status.equalsIgnoreCase(p.getStatus()))
                .sorted(Comparator.comparing(p -> p.getId()))
                .map(view::probeDto).toList();
    }

    @GetMapping("/signals")
    @Operation(summary = "Часові ряди сутності на сітці 10 хв (сирі й нормалізовані значення)")
    public List<Dtos.SeriesDto> signals(@RequestParam String entity,
                                        @RequestParam(required = false) String signal,
                                        @RequestParam(required = false) String from,
                                        @RequestParam(required = false) String to) {
        Instant t = TimeParams.parse(to, Instant.now());
        Instant f = TimeParams.parse(from, t.minus(Duration.ofDays(3)));
        if (!f.isBefore(t)) {
            throw new IllegalArgumentException("'from' must be before 'to'");
        }
        if (Duration.between(f, t).toDays() > 120) {
            throw new IllegalArgumentException("Period is limited to 120 days");
        }
        Set<String> sigs = signal == null || signal.isBlank() ? Set.of()
                : Arrays.stream(signal.split(",")).map(String::trim).collect(Collectors.toSet());
        return view.series(entity, sigs, f, t);
    }

    @GetMapping("/map")
    @Operation(summary = "Стан мережі в момент часу: індекс здоров'я сутностей, стан зондів, активні події")
    public Dtos.MapStateDto map(@RequestParam(required = false) String at,
                                @RequestParam(required = false) String detector,
                                @RequestParam(required = false) String fusion) {
        Instant a = at == null || at.isBlank() ? null : TimeParams.parse(at, null);
        return view.mapState(a, methods.detector(detector), methods.fusion(fusion));
    }

    @GetMapping(value = "/geo/regions", produces = "application/geo+json")
    @Operation(summary = "Межі областей України (GeoJSON, ISO 3166-2:UA)")
    public ResponseEntity<Resource> regions() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/geo+json"))
                .body(new ClassPathResource(RegionDirectory.GEOJSON));
    }
}
