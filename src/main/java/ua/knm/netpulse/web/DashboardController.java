package ua.knm.netpulse.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.detection.DetectorFactory;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.fusion.FusionFactory;
import ua.knm.netpulse.normalizer.EntityRegistry;

/**
 * Сторінки інтерфейсу (Thymeleaf + Leaflet + Chart.js).
 */
@Controller
public class DashboardController {

    private final EntityRegistry registry;
    private final NetPulseProperties props;

    public DashboardController(EntityRegistry registry, NetPulseProperties props) {
        this.registry = registry;
        this.props = props;
    }

    @GetMapping("/")
    public String index() {
        return "redirect:/dashboard";
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        common(model);
        return "dashboard";
    }

    @GetMapping("/events/{id}")
    public String event(@PathVariable long id, Model model) {
        common(model);
        model.addAttribute("eventId", id);
        return "event";
    }

    private void common(Model model) {
        model.addAttribute("regions", registry.byType(EntityType.REGION));
        model.addAttribute("providers", registry.byType(EntityType.ASN));
        model.addAttribute("detectors", DetectorFactory.ALL);
        model.addAttribute("fusions", FusionFactory.ALL);
        model.addAttribute("defaultDetector", props.getDetection().getDefaultDetector());
        model.addAttribute("defaultFusion", props.getDetection().getDefaultFusion());
    }
}
