package ua.knm.netpulse.collector.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Результат одного запуску колектора: сирі спостереження, нативні події джерела,
 * зонди та зміни їхнього стану.
 */
public final class CollectedBatch {
    private final String collector;
    private final List<RawObservation> observations = new ArrayList<>();
    private final List<SourceEventDraft> events = new ArrayList<>();
    private final List<ProbeInfo> probes = new ArrayList<>();
    private final List<ProbeStatusChange> statusChanges = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private int requests;

    public CollectedBatch(String collector) {
        this.collector = collector;
    }

    public String collector() { return collector; }
    public List<RawObservation> observations() { return observations; }
    public List<SourceEventDraft> events() { return events; }
    public List<ProbeInfo> probes() { return probes; }
    public List<ProbeStatusChange> statusChanges() { return statusChanges; }
    /** @return часткові помилки (напр. недоступна одна сутність) */
    public List<String> warnings() { return warnings; }
    public int requests() { return requests; }
    public void addRequests(int n) { requests += n; }

    /** @return загальна кількість записів */
    public int size() {
        return observations.size() + events.size() + probes.size() + statusChanges.size();
    }
}
