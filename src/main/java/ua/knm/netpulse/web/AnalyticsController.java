package ua.knm.netpulse.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ua.knm.netpulse.analytics.HealthIndexService;
import ua.knm.netpulse.analytics.OutageAnalyticsService;
import ua.knm.netpulse.domain.EntityType;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Аналітика: рейтинг провайдерів, статистика областей, порівняння джерел, теплова карта.
 */
@RestController
@RequestMapping("/api/analytics")
@Tag(name = "Analytics", description = "Статистика відключень, стійкість, патерни, порівняння джерел")
public class AnalyticsController {

    private final OutageAnalyticsService analytics;
    private final HealthIndexService health;
    private final MethodSelector methods;

    public AnalyticsController(OutageAnalyticsService analytics, HealthIndexService health, MethodSelector methods) {
        this.analytics = analytics;
        this.health = health;
        this.methods = methods;
    }

    private Instant to(String to) {
        return TimeParams.parse(to, Instant.now());
    }

    private Instant from(String from, Instant to) {
        return TimeParams.parse(from, to.minus(Duration.ofDays(30)));
    }

    @GetMapping("/providers")
    @Operation(summary = "Стійкість провайдерів: кількість і тривалість відключень, доступність, індекс здоров'я")
    public List<OutageAnalyticsService.EntityStats> providers(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                                              @RequestParam(defaultValue = "0") double minConfidence,
                                                              @RequestParam(required = false) String detector, @RequestParam(required = false) String fusion) {
        Instant t = to(to);
        return analytics.entityStats(EntityType.ASN, methods.detector(detector), methods.fusion(fusion), from(from, t), t, minConfidence);
    }

    @GetMapping("/regions")
    @Operation(summary = "Статистика відключень по областях")
    public List<OutageAnalyticsService.EntityStats> regions(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                                            @RequestParam(defaultValue = "0") double minConfidence,
                                                            @RequestParam(required = false) String detector, @RequestParam(required = false) String fusion) {
        Instant t = to(to);
        return analytics.entityStats(EntityType.REGION, methods.detector(detector), methods.fusion(fusion), from(from, t), t, minConfidence);
    }

    @GetMapping("/sources")
    @Operation(summary = "Порівняння джерел: хто виявляє першим, середня затримка, унікальні події")
    public List<OutageAnalyticsService.SourceStats> sources(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                                            @RequestParam(defaultValue = "0") double minConfidence,
                                                            @RequestParam(required = false) String detector, @RequestParam(required = false) String fusion) {
        Instant t = to(to);
        return analytics.sources(methods.detector(detector), methods.fusion(fusion), from(from, t), t, minConfidence);
    }

    @GetMapping("/heatmap")
    @Operation(summary = "Теплова карта «день тижня × година» (київський час)")
    public OutageAnalyticsService.Heatmap heatmap(@RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                                  @RequestParam(defaultValue = "0") double minConfidence,
                                                  @RequestParam(required = false) String entity,
                                                  @RequestParam(required = false) String detector, @RequestParam(required = false) String fusion) {
        Instant t = to(to);
        return analytics.heatmap(methods.detector(detector), methods.fusion(fusion), from(from, t), t, minConfidence, entity);
    }

    @GetMapping("/health")
    @Operation(summary = "Індекс здоров'я мережі (0–100) по сутностях у момент часу")
    public Collection<HealthIndexService.Health> health(@RequestParam(required = false) String at) {
        return health.compute(at == null ? null : TimeParams.parse(at, null)).values();
    }
}
