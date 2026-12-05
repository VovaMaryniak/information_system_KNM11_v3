package ua.knm.netpulse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Внесок окремого джерела/сигналу в узгоджену подію: коли воно побачило збій,
 * із якою затримкою відносно найранішого джерела і наскільки глибоким було падіння.
 */
@Entity
@Table(name = "event_contribution")
public class EventContribution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outage_id")
    private OutageEvent outage;

    @Column(name = "source_event_id")
    private Long sourceEventId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Source source;

    @Column(nullable = false, length = 32)
    private String signal;

    @Column(name = "entity_key", length = 32)
    private String entityKey;

    @Column(name = "start_ts", nullable = false)
    private Instant start;

    @Column(name = "end_ts", nullable = false)
    private Instant end;

    private double depth;

    @Column(name = "delay_min")
    private long delayMinutes;

    protected EventContribution() {
    }

    public EventContribution(Long sourceEventId, Source source, String signal, String entityKey,
                             Instant start, Instant end, double depth, long delayMinutes) {
        this.sourceEventId = sourceEventId;
        this.source = source;
        this.signal = signal;
        this.entityKey = entityKey;
        this.start = start;
        this.end = end;
        this.depth = depth;
        this.delayMinutes = delayMinutes;
    }

    public Long getId() { return id; }
    public OutageEvent getOutage() { return outage; }
    void setOutage(OutageEvent outage) { this.outage = outage; }
    public Long getSourceEventId() { return sourceEventId; }
    public Source getSource() { return source; }
    public String getSignal() { return signal; }
    public String getEntityKey() { return entityKey; }
    public Instant getStart() { return start; }
    public Instant getEnd() { return end; }
    public double getDepth() { return depth; }
    public long getDelayMinutes() { return delayMinutes; }
}
