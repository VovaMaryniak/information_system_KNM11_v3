package ua.knm.netpulse.analytics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.Alert;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.domain.OutageEvent;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.repository.AlertRepository;
import ua.knm.netpulse.repository.OutageEventRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Формує сповіщення: падіння сигналу області, країни чи великого провайдера більше ніж
 * на {@code minDepth} (30%) з достовірністю ≥ {@code minConfidence} (0.6). Оцінюються
 * події основної комбінації методів (налаштування {@code netpulse.detection.default-*}).
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    private final OutageEventRepository outages;
    private final AlertRepository alerts;
    private final EntityRegistry registry;
    private final NetPulseProperties props;

    public AlertService(OutageEventRepository outages, AlertRepository alerts, EntityRegistry registry, NetPulseProperties props) {
        this.outages = outages;
        this.alerts = alerts;
        this.registry = registry;
        this.props = props;
    }

    /**
     * Перевіряє події, що закінчуються після {@code from}.
     *
     * @param from початок вікна
     * @return кількість нових сповіщень
     */
    @Transactional
    public int evaluate(Instant from) {
        var d = props.getDetection();
        var a = props.getAlerts();
        List<OutageEvent> events = outages.search(d.getDefaultDetector(), d.getDefaultFusion(), from, Instant.now().plus(Duration.ofDays(1)),
                a.getMinConfidence());
        int created = 0;
        for (OutageEvent o : events) {
            if (!qualifies(o)) {
                continue;
            }
            var existing = alerts.findByEventKey(o.getEventKey());
            if (existing.isPresent()) {
                existing.get().update(o.getEnd(), o.getDepth(), o.getConfidence());
                continue;
            }
            String name = registry.displayName(o.getEntityKey());
            String msg = String.format(Locale.ROOT, "%s: падіння сигналу на %.0f%% (достовірність %.2f, джерел: %d, першим виявив %s)",
                    name, o.getDepth() * 100, o.getConfidence(), o.getSourceCount(), o.getFirstSource());
            alerts.save(new Alert(o.getEventKey(), o.getEntityKey(), Instant.now(), o.getStart(), o.getEnd(), o.getDepth(),
                    o.getConfidence(), o.getDepth() >= 0.6 ? "critical" : "warning", msg));
            created++;
        }
        if (created > 0) {
            log.info("Created {} alerts", created);
        }
        return created;
    }

    /**
     * Чи відповідає подія умовам сповіщення.
     *
     * @param o подія
     * @return true, якщо так
     */
    public boolean qualifies(OutageEvent o) {
        if (o.getDepth() < props.getAlerts().getMinDepth() || o.getConfidence() < props.getAlerts().getMinConfidence()) {
            return false;
        }
        return registry.get(o.getEntityKey())
                .map(e -> e.getType() != EntityType.ASN || e.isMajor())
                .orElse(false);
    }

    /**
     * Активні сповіщення для банера: подія триває або закінчилась не раніше ніж {@code recent} тому.
     *
     * @param recent вікно актуальності
     * @return сповіщення
     */
    @Transactional(readOnly = true)
    public List<Alert> active(Duration recent) {
        Instant since = Instant.now().minus(recent);
        return alerts.findTop100ByOrderByEventStartDesc().stream()
                .filter(x -> x.getEventEnd() == null || x.getEventEnd().isAfter(since))
                .toList();
    }

    /** @return останні сповіщення */
    @Transactional(readOnly = true)
    public List<Alert> recent() {
        return alerts.findTop100ByOrderByEventStartDesc();
    }

    /** @return назва сутності сповіщення */
    public String entityName(String key) {
        return registry.get(key).map(MonitoredEntity::getNameUk).orElse(key);
    }
}
