package ua.knm.netpulse.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Узгоджена подія відключення, отримана злиттям подій кількох джерел.
 * Ключ {@code eventKey} детермінований, тож повторне злиття не створює дублікатів.
 */
@Entity
@Table(name = "outage_event")
public class OutageEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_key", nullable = false, unique = true, length = 128)
    private String eventKey;

    @Column(name = "entity_key", nullable = false, length = 32)
    private String entityKey;

    @Column(nullable = false, length = 32)
    private String detector;

    @Column(nullable = false, length = 32)
    private String fusion;

    @Column(name = "start_ts", nullable = false)
    private Instant start;

    @Column(name = "end_ts", nullable = false)
    private Instant end;

    private double confidence;
    private double depth;

    @Column(name = "source_count")
    private int sourceCount;

    @Column(name = "signal_count")
    private int signalCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "first_source", length = 16)
    private Source firstSource;

    @Column(name = "probes_offline")
    private int probesOffline;

    @Column(name = "offline_probe_ids", length = 2000)
    private String offlineProbeIds;

    @Column(name = "related_entities", length = 1000)
    private String relatedEntities;

    @OneToMany(mappedBy = "outage", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("start ASC")
    private List<EventContribution> contributions = new ArrayList<>();

    protected OutageEvent() {
    }

    public OutageEvent(String eventKey, String entityKey, String detector, String fusion, Instant start, Instant end) {
        this.eventKey = eventKey;
        this.entityKey = entityKey;
        this.detector = detector;
        this.fusion = fusion;
        this.start = start;
        this.end = end;
    }

    /** @return тривалість у хвилинах */
    public long durationMinutes() {
        return Duration.between(start, end).toMinutes();
    }

    /**
     * Додає внесок джерела, встановлюючи зворотний зв'язок.
     *
     * @param c внесок
     */
    public void addContribution(EventContribution c) {
        c.setOutage(this);
        contributions.add(c);
    }

    public Long getId() { return id; }
    public String getEventKey() { return eventKey; }
    public String getEntityKey() { return entityKey; }
    public String getDetector() { return detector; }
    public String getFusion() { return fusion; }
    public Instant getStart() { return start; }
    public Instant getEnd() { return end; }
    public void setEnd(Instant end) { this.end = end; }
    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }
    public double getDepth() { return depth; }
    public void setDepth(double depth) { this.depth = depth; }
    public int getSourceCount() { return sourceCount; }
    public void setSourceCount(int sourceCount) { this.sourceCount = sourceCount; }
    public int getSignalCount() { return signalCount; }
    public void setSignalCount(int signalCount) { this.signalCount = signalCount; }
    public Source getFirstSource() { return firstSource; }
    public void setFirstSource(Source firstSource) { this.firstSource = firstSource; }
    public int getProbesOffline() { return probesOffline; }
    public void setProbesOffline(int probesOffline) { this.probesOffline = probesOffline; }
    public String getOfflineProbeIds() { return offlineProbeIds; }
    public void setOfflineProbeIds(String offlineProbeIds) { this.offlineProbeIds = offlineProbeIds; }
    public String getRelatedEntities() { return relatedEntities; }
    public void setRelatedEntities(String relatedEntities) { this.relatedEntities = relatedEntities; }
    public List<EventContribution> getContributions() { return contributions; }
}
