package ua.knm.netpulse.normalizer;

import ua.knm.netpulse.collector.dto.RawObservation;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.repository.SignalPointRow;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Агрегує результати вимірювань окремих зондів (RTT, втрати) до рівня області,
 * провайдера і країни на єдиній сітці: спершу середнє по зонду в слоті, потім медіана
 * RTT і середні втрати по зондах сутності.
 */
public final class ProbeAggregator {

    private final Duration grid;
    private final String country;
    private final Set<Integer> monitoredAsns;

    public ProbeAggregator(Duration grid, String country, Set<Integer> monitoredAsns) {
        this.grid = grid;
        this.country = country;
        this.monitoredAsns = monitoredAsns;
    }

    /**
     * @param obs    спостереження з ключами {@code probe:ID}
     * @param probes довідник зондів
     * @return вирівняні точки для сутностей
     */
    public List<SignalPointRow> aggregate(List<RawObservation> obs, Map<Long, Probe> probes) {
        long g = grid.getSeconds();
        // signal -> probe -> slot -> [sum, count]
        Map<String, Map<Long, Map<Long, double[]>>> perProbe = new TreeMap<>();
        for (RawObservation o : obs) {
            long id = Long.parseLong(o.entityKey().substring("probe:".length()));
            long slot = Math.floorDiv(o.ts().getEpochSecond(), g) * g;
            double[] a = perProbe.computeIfAbsent(o.signal(), k -> new TreeMap<>())
                    .computeIfAbsent(id, k -> new TreeMap<>())
                    .computeIfAbsent(slot, k -> new double[2]);
            a[0] += o.value();
            a[1]++;
        }
        List<SignalPointRow> out = new ArrayList<>();
        for (var sig : perProbe.entrySet()) {
            boolean rtt = SignalType.ATLAS_RTT.key().equals(sig.getKey());
            // entity -> slot -> values
            Map<String, Map<Long, List<Double>>> perEntity = new TreeMap<>();
            for (var pe : sig.getValue().entrySet()) {
                Probe p = probes.get(pe.getKey());
                if (p == null) {
                    continue;
                }
                List<String> keys = new ArrayList<>();
                keys.add(country);
                if (p.getRegionKey() != null) {
                    keys.add(p.getRegionKey());
                }
                if (p.getAsn() != null && monitoredAsns.contains(p.getAsn())) {
                    keys.add(ProviderDirectory.key(p.getAsn()));
                }
                for (var s : pe.getValue().entrySet()) {
                    double v = s.getValue()[0] / s.getValue()[1];
                    for (String k : keys) {
                        perEntity.computeIfAbsent(k, x -> new TreeMap<>()).computeIfAbsent(s.getKey(), x -> new ArrayList<>()).add(v);
                    }
                }
            }
            for (var e : perEntity.entrySet()) {
                for (var s : e.getValue().entrySet()) {
                    double[] vals = s.getValue().stream().mapToDouble(Double::doubleValue).toArray();
                    double v = rtt ? SeasonalBaseline.Stats.median(vals, vals.length)
                            : s.getValue().stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
                    out.add(new SignalPointRow(e.getKey(), sig.getKey(), Instant.ofEpochSecond(s.getKey()), Source.ATLAS, v, false));
                }
            }
        }
        return out;
    }
}
