package ua.knm.netpulse.normalizer;

import org.springframework.stereotype.Component;
import ua.knm.netpulse.config.NetPulseProperties;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Єдиний довідник провайдерів: ASN ↔ назва. Початковий список береться з
 * {@code application.yml}, офіційні назви уточнюються через RIPEstat {@code as-overview}.
 */
@Component
public class ProviderDirectory {

    private final Map<Integer, NetPulseProperties.ProviderConfig> byAsn = new LinkedHashMap<>();
    private final Map<Integer, String> holders = new LinkedHashMap<>();

    public ProviderDirectory(NetPulseProperties props) {
        for (NetPulseProperties.ProviderConfig p : props.getProviders()) {
            byAsn.put(p.getAsn(), p);
        }
    }

    /** @return ASN провайдерів у порядку конфігурації */
    public List<Integer> asns() {
        return List.copyOf(byAsn.keySet());
    }

    /** @return true, якщо ASN відстежується */
    public boolean isMonitored(Integer asn) {
        return asn != null && byAsn.containsKey(asn);
    }

    /** @return канонічний ключ сутності для ASN */
    public static String key(int asn) {
        return "AS" + asn;
    }

    /**
     * @param key ключ виду {@code AS15895}
     * @return номер ASN
     */
    public static int asnOf(String key) {
        return Integer.parseInt(key.substring(2));
    }

    /** @return коротка назва провайдера (з конфігурації) */
    public String displayName(int asn) {
        return Optional.ofNullable(byAsn.get(asn)).map(NetPulseProperties.ProviderConfig::getName).orElse("AS" + asn);
    }

    /** @return true для «великого» провайдера (для сповіщень) */
    public boolean isMajor(int asn) {
        return Optional.ofNullable(byAsn.get(asn)).map(NetPulseProperties.ProviderConfig::isMajor).orElse(false);
    }

    /**
     * Запамʼятовує офіційну назву власника ASN з RIPEstat.
     *
     * @param asn    номер
     * @param holder назва з as-overview
     */
    public void registerHolder(int asn, String holder) {
        holders.put(asn, holder);
    }

    /** @return офіційна назва з RIPEstat, якщо відома */
    public Optional<String> holder(int asn) {
        return Optional.ofNullable(holders.get(asn));
    }

    /** @return незмінна карта офіційних назв */
    public Map<Integer, String> holders() {
        return Collections.unmodifiableMap(holders);
    }
}
