package ua.knm.netpulse.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import ua.knm.netpulse.detection.DetectorFactory;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.fusion.FusionFactory;
import ua.knm.netpulse.domain.MonitoredEntity;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.ui.HumanFormatter;

import java.text.Collator;
import java.util.Comparator;

/**
 * Сторінки інтерфейсу (Thymeleaf + Leaflet + Chart.js): «Що зараз», «Карта», «Збої», сторінка
 * збою, «Провайдери», «Області», «Як це працює», «Для дослідника». Старі адреси
 * ({@code /dashboard}, {@code /events/{id}}) перенаправляються на нові.
 */
@Controller
public class DashboardController {

    private final EntityRegistry registry;
    private final boolean h2Console;

    public DashboardController(EntityRegistry registry,
                               @Value("${spring.h2.console.enabled:false}") boolean h2Console) {
        this.registry = registry;
        this.h2Console = h2Console;
    }

    @GetMapping("/")
    public String now(Model model) {
        return page(model, "now");
    }

    @GetMapping("/map")
    public String map(Model model) {
        return page(model, "map");
    }

    @GetMapping("/outages")
    public String outages(Model model) {
        return page(model, "outages");
    }

    @GetMapping("/outages/{id}")
    public String outage(@PathVariable long id, Model model) {
        model.addAttribute("eventId", id);
        return page(model, "outage");
    }

    @GetMapping("/providers")
    public String providers(Model model) {
        model.addAttribute("rankingType", "providers");
        return page(model, "ranking");
    }

    @GetMapping("/regions")
    public String regions(Model model) {
        model.addAttribute("rankingType", "regions");
        return page(model, "ranking");
    }

    @GetMapping("/how-it-works")
    public String how(Model model) {
        model.addAttribute("signals", java.util.Arrays.stream(ua.knm.netpulse.domain.SignalType.values())
                .map(st -> java.util.Map.of("key", st.key(), "source", st.source().name())).toList());
        return page(model, "how");
    }

    @GetMapping("/research")
    public String research(Model model) {
        model.addAttribute("detectors", DetectorFactory.ALL);
        model.addAttribute("fusions", FusionFactory.ALL);
        model.addAttribute("entities", registry.all());
        model.addAttribute("h2Console", h2Console);
        return page(model, "research");
    }

    @GetMapping("/dashboard")
    public String legacyDashboard() {
        return "redirect:/";
    }

    @GetMapping("/events/{id}")
    public String legacyEvent(@PathVariable long id) {
        return "redirect:/outages/" + id;
    }

    private String page(Model model, String view) {
        Collator uk = Collator.getInstance(HumanFormatter.UK);
        model.addAttribute("regions", registry.byType(EntityType.REGION).stream()
                .sorted(Comparator.comparing(MonitoredEntity::getNameUk, uk)).toList());
        model.addAttribute("providers", registry.byType(EntityType.ASN));
        return view;
    }
}
