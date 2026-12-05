package ua.knm.netpulse.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Каталог сигналів, які збирає система. Кожен сигнал має джерело, орієнтацію
 * (чи погіршення означає падіння, чи зростання значення) та спосіб агрегації
 * при вирівнюванні на єдину сітку.
 */
public enum SignalType {
    IODA_BGP("ioda.bgp", Source.IODA, "IODA BGP (видимі /24)", Orientation.DROP, Aggregation.MEAN, true),
    IODA_ACTIVE("ioda.active", Source.IODA, "IODA Active Probing", Orientation.DROP, Aggregation.MEAN, true),
    IODA_TELESCOPE("ioda.telescope", Source.IODA, "IODA Telescope (Merit NT)", Orientation.DROP, Aggregation.MEAN, true),
    IODA_GTR("ioda.gtr", Source.IODA, "Google Transparency Report", Orientation.DROP, Aggregation.MEAN, true),
    ATLAS_ONLINE("atlas.online", Source.ATLAS, "RIPE Atlas: частка онлайн-зондів", Orientation.DROP, Aggregation.MEAN, true),
    ATLAS_RTT("atlas.rtt", Source.ATLAS, "RIPE Atlas: медіанна RTT до k-root, мс", Orientation.RISE, Aggregation.MEAN, true),
    ATLAS_LOSS("atlas.loss", Source.ATLAS, "RIPE Atlas: втрати пакетів, %", Orientation.RISE, Aggregation.MEAN, true),
    RIPE_VISIBILITY("ripe.visibility", Source.RIPESTAT, "RIPEstat: видимість префіксів (частка пірів RIS)", Orientation.DROP, Aggregation.LAST, true),
    RIPE_PREFIXES("ripe.prefixes", Source.RIPESTAT, "RIPEstat: кількість видимих префіксів", Orientation.DROP, Aggregation.LAST, true),
    RIPE_UPDATES("ripe.updates", Source.RIPESTAT, "RIPEstat: BGP-оновлення за 10 хв", Orientation.RISE, Aggregation.SUM, false);

    /** Напрям, у якому зміна сигналу означає погіршення зв'язку. */
    public enum Orientation { DROP, RISE }

    /** Спосіб агрегації значень, що потрапили в один слот сітки. */
    public enum Aggregation { MEAN, LAST, SUM }

    private final String key;
    private final Source source;
    private final String label;
    private final Orientation orientation;
    private final Aggregation aggregation;
    private final boolean detectable;

    SignalType(String key, Source source, String label, Orientation orientation, Aggregation aggregation, boolean detectable) {
        this.key = key;
        this.source = source;
        this.label = label;
        this.orientation = orientation;
        this.aggregation = aggregation;
        this.detectable = detectable;
    }

    public String key() { return key; }
    public Source source() { return source; }
    public String label() { return label; }
    public Orientation orientation() { return orientation; }
    public Aggregation aggregation() { return aggregation; }
    public boolean detectable() { return detectable; }

    /**
     * Перетворює сире значення на «показник здоров'я», для якого погіршення завжди є падінням.
     * Для втрат використовується {@code 100 - loss}, для RTT — {@code 1000 / rtt}.
     *
     * @param raw сире значення
     * @return значення, орієнтоване на падіння
     */
    public double healthValue(double raw) {
        if (Double.isNaN(raw)) {
            return Double.NaN;
        }
        return switch (this) {
            case ATLAS_LOSS -> 100.0 - raw;
            case ATLAS_RTT -> raw <= 0 ? Double.NaN : 1000.0 / raw;
            default -> raw;
        };
    }

    /**
     * Пошук сигналу за ключем.
     *
     * @param key ключ, напр. {@code ioda.bgp}
     * @return сигнал, якщо відомий
     */
    public static Optional<SignalType> byKey(String key) {
        return Arrays.stream(values()).filter(s -> s.key.equals(key)).findFirst();
    }

    /**
     * @return сигнали, придатні для виявлення відключень
     */
    public static List<SignalType> detectableSignals() {
        return Arrays.stream(values()).filter(SignalType::detectable).toList();
    }
}
