package ua.knm.netpulse.web;

import org.springframework.stereotype.Component;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.detection.DetectorFactory;
import ua.knm.netpulse.fusion.FusionFactory;

/**
 * Вибір методу виявлення/злиття з параметрів запиту з перевіркою допустимих значень.
 */
@Component
public class MethodSelector {

    private final NetPulseProperties props;

    public MethodSelector(NetPulseProperties props) {
        this.props = props;
    }

    /** @return детектор із запиту або за замовчуванням */
    public String detector(String value) {
        String d = value == null || value.isBlank() ? props.getDetection().getDefaultDetector() : value.trim();
        if (!DetectorFactory.ALL.contains(d)) {
            throw new IllegalArgumentException("Unknown detector '" + d + "', allowed: " + DetectorFactory.ALL);
        }
        return d;
    }

    /** @return стратегія злиття із запиту або за замовчуванням */
    public String fusion(String value) {
        String f = value == null || value.isBlank() ? props.getDetection().getDefaultFusion() : value.trim();
        if (!FusionFactory.ALL.contains(f)) {
            throw new IllegalArgumentException("Unknown fusion '" + f + "', allowed: " + FusionFactory.ALL);
        }
        return f;
    }
}
