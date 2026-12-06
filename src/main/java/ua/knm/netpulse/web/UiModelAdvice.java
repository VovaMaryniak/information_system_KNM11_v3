package ua.knm.netpulse.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.ui.UiMessages;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Спільні атрибути моделі для всіх сторінок: тексти для JavaScript і налаштування інтерфейсу
 * (пороги статусів, впевненості, період автооновлення).
 */
@ControllerAdvice(annotations = Controller.class)
public class UiModelAdvice {

    private final UiMessages messages;
    private final NetPulseProperties props;

    public UiModelAdvice(UiMessages messages, NetPulseProperties props) {
        this.messages = messages;
        this.props = props;
    }

    @ModelAttribute
    public void common(Model model) {
        model.addAttribute("uiMessages", messages.all());
        NetPulseProperties.Ui ui = props.getUi();
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("statusOk", ui.getStatusOk());
        cfg.put("statusDegraded", ui.getStatusDegraded());
        cfg.put("statusSerious", ui.getStatusSerious());
        cfg.put("confidenceHigh", ui.getConfidenceHigh());
        cfg.put("confidenceMedium", ui.getConfidenceMedium());
        cfg.put("publicMinConfidence", ui.getPublicMinConfidence());
        cfg.put("autoRefreshSeconds", ui.getAutoRefreshSeconds());
        cfg.put("zone", ui.getZone());
        cfg.put("defaultDetector", props.getDetection().getDefaultDetector());
        cfg.put("defaultFusion", props.getDetection().getDefaultFusion());
        model.addAttribute("uiConfig", cfg);
    }
}
