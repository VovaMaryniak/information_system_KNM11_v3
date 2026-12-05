package ua.knm.netpulse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;

/**
 * Аномалія, виявлена в одному сигналі одного джерела (або подія, опублікована самим
 * джерелом — детектор {@code ioda-native}).
 */
@Entity
@Table(name = "source_event")
public class SourceEvent {

    /** Ідентифікатор «детектора» для подій, які публікує IODA. */
    public static final String NATIVE_IODA = "ioda-native";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Source source;

    @Column(name = "entity_key", nullable = false, length = 32)
    private String entityKey;

    @Column(nullable = false, length = 32)
    private String signal;

    @Column(nullable = false, length = 32)
    private String detector;

    @Column(name = "start_ts", nullable = false)
    private Instant start;

    @Column(name = "end_ts", nullable = false)
    private Instant end;

    private double depth;

    @Column(name = "min_value")
    private Double minValue;

    @Column(name = "baseline_value")
    private Double baselineValue;

    private Double score;

    @Column(name = "probes_offline")
    private int probesOffline;

    protected SourceEvent() {
    }

    public SourceEvent(Source source, String entityKey, String signal, String detector, Instant start, Instant end, double depth) {
        this.source = source;
        this.entityKey = entityKey;
        this.signal = signal;
        this.detector = detector;
        this.start = start;
        this.end = end;
        this.depth = depth;
    }

    /** @return тривалість події */
    public Duration duration() {
        return Duration.between(start, end);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Source getSource() { return source; }
    public String getEntityKey() { return entityKey; }
    public String getSignal() { return signal; }
    public String getDetector() { return detector; }
    public Instant getStart() { return start; }
    public Instant getEnd() { return end; }
    public double getDepth() { return depth; }
    public Double getMinValue() { return minValue; }
    public void setMinValue(Double minValue) { this.minValue = minValue; }
    public Double getBaselineValue() { return baselineValue; }
    public void setBaselineValue(Double baselineValue) { this.baselineValue = baselineValue; }
    public Double getScore() { return score; }
    public void setScore(Double score) { this.score = score; }
    public int getProbesOffline() { return probesOffline; }
    public void setProbesOffline(int probesOffline) { this.probesOffline = probesOffline; }
}
