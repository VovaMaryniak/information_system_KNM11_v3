package ua.knm.netpulse.normalizer;

import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.domain.ProbeStatusEvent;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.repository.SignalPointRow;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Будує сигнал «частка онлайн-зондів» RIPE Atlas по області, провайдеру і країні на сітці.
 * <p>
 * Для кожного зонда з подій connect/disconnect відновлюються інтервали стану. У слоті
 * враховується частка часу, коли зонд був підключений. Зонд не входить у знаменник,
 * якщо його стан невідомий або він безперервно відключений довше за {@code deadAfter}
 * (покинутий зонд — не ознака збою).
 */
public final class AtlasAvailabilityBuilder {

    /** Сегмент стану зонда [start, end). */
    public record Segment(long start, long end, Boolean connected) {
    }

    private final Duration grid;
    private final Duration deadAfter;
    private final String country;
    private final Set<Integer> monitoredAsns;

    /**
     * @param grid          крок сітки
     * @param deadAfter     після якого часу відключений зонд вважається покинутим
     * @param country       код країни
     * @param monitoredAsns ASN, для яких будується сигнал
     */
    public AtlasAvailabilityBuilder(Duration grid, Duration deadAfter, String country, Collection<Integer> monitoredAsns) {
        this.grid = grid;
        this.deadAfter = deadAfter;
        this.country = country;
        this.monitoredAsns = Set.copyOf(monitoredAsns);
    }

    /**
     * Обчислює сигнал для вікна.
     *
     * @param probes зонди
     * @param events усі відомі події стану (будь-якого порядку)
     * @param from   початок вікна
     * @param to     кінець вікна
     * @return точки {@code atlas.online} для країни, областей і провайдерів
     */
    public List<SignalPointRow> build(Collection<Probe> probes, Collection<ProbeStatusEvent> events, Instant from, Instant to) {
        long g = grid.getSeconds();
        long start = TimeSeriesAligner.floor(from, grid).getEpochSecond();
        int n = (int) ((to.getEpochSecond() - start) / g);
        if (n <= 0) {
            return List.of();
        }
        Map<Long, List<ProbeStatusEvent>> byProbe = new LinkedHashMap<>();
        for (ProbeStatusEvent e : events) {
            byProbe.computeIfAbsent(e.getProbeId(), k -> new ArrayList<>()).add(e);
        }
        Map<String, double[]> sum = new LinkedHashMap<>();
        Map<String, int[]> cnt = new LinkedHashMap<>();
        for (Probe p : probes) {
            List<ProbeStatusEvent> evs = byProbe.get(p.getId());
            if (evs == null || evs.isEmpty()) {
                continue;
            }
            List<Segment> segs = segments(evs, to.getEpochSecond());
            List<String> keys = new ArrayList<>();
            keys.add(country);
            if (p.getRegionKey() != null) {
                keys.add(p.getRegionKey());
            }
            if (p.getAsn() != null && monitoredAsns.contains(p.getAsn())) {
                keys.add(ProviderDirectory.key(p.getAsn()));
            }
            for (int i = 0; i < n; i++) {
                long s0 = start + i * g;
                double frac = connectedFraction(segs, s0, s0 + g);
                if (Double.isNaN(frac)) {
                    continue;
                }
                for (String k : keys) {
                    sum.computeIfAbsent(k, x -> new double[n])[i] += frac;
                    cnt.computeIfAbsent(k, x -> new int[n])[i]++;
                }
            }
        }
        List<SignalPointRow> out = new ArrayList<>();
        for (Map.Entry<String, double[]> e : sum.entrySet()) {
            int[] c = cnt.get(e.getKey());
            for (int i = 0; i < n; i++) {
                if (c[i] > 0) {
                    out.add(new SignalPointRow(e.getKey(), SignalType.ATLAS_ONLINE.key(), Instant.ofEpochSecond(start + i * g),
                            Source.ATLAS, e.getValue()[i] / c[i], false));
                }
            }
        }
        return out;
    }

    /**
     * Відновлює сегменти стану з подій (дублікати й однакові послідовні стани зливаються).
     */
    public List<Segment> segments(List<ProbeStatusEvent> evs, long until) {
        List<ProbeStatusEvent> sorted = new ArrayList<>(evs);
        sorted.sort(Comparator.comparing(ProbeStatusEvent::getTs));
        List<Segment> segs = new ArrayList<>();
        ProbeStatusEvent first = sorted.get(0);
        // до першої події: якщо перша подія — відключення, зонд був підключений
        segs.add(new Segment(Long.MIN_VALUE, first.getTs().getEpochSecond(), first.isConnected() ? null : Boolean.TRUE));
        Boolean state = first.isConnected();
        long since = first.getTs().getEpochSecond();
        for (int i = 1; i < sorted.size(); i++) {
            ProbeStatusEvent e = sorted.get(i);
            if (e.isConnected() == state) {
                continue;
            }
            long t = e.getTs().getEpochSecond();
            segs.add(new Segment(since, t, state));
            state = e.isConnected();
            since = t;
        }
        segs.add(new Segment(since, Math.max(until, since), state));
        return segs;
    }

    /**
     * Частка часу [a, b), коли зонд був підключений, серед часу з відомим станом.
     *
     * @return частка або NaN, якщо зонд не враховується
     */
    public double connectedFraction(List<Segment> segs, long a, long b) {
        long known = 0;
        long up = 0;
        long dead = deadAfter.getSeconds();
        for (Segment s : segs) {
            long lo = Math.max(a, s.start());
            long hi = Math.min(b, s.end());
            if (hi <= lo || s.connected() == null) {
                continue;
            }
            if (!s.connected() && lo - s.start() > dead) {
                continue; // покинутий зонд
            }
            known += hi - lo;
            if (s.connected()) {
                up += hi - lo;
            }
        }
        return known == 0 ? Double.NaN : (double) up / known;
    }

    /**
     * Зонди, які були відключені хоча б частину інтервалу [a, b).
     *
     * @param events події одного або кількох зондів
     * @return ідентифікатори відключених зондів
     */
    public Set<Long> offlineDuring(Collection<ProbeStatusEvent> events, Instant a, Instant b) {
        Map<Long, List<ProbeStatusEvent>> byProbe = new LinkedHashMap<>();
        for (ProbeStatusEvent e : events) {
            byProbe.computeIfAbsent(e.getProbeId(), k -> new ArrayList<>()).add(e);
        }
        Set<Long> out = new TreeSet<>();
        byProbe.forEach((id, evs) -> {
            double f = connectedFraction(segments(evs, b.getEpochSecond()), a.getEpochSecond(), b.getEpochSecond());
            if (!Double.isNaN(f) && f < 0.999) {
                out.add(id);
            }
        });
        return out;
    }
}
