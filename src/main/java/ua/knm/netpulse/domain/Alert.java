package ua.knm.netpulse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Сповіщення про значне падіння сигналу області чи великого провайдера.
 * Унікальне за ключем узгодженої події, тож повторний аналіз не дублює сповіщення.
 */
@Entity
@Table(name = "alert")
public class Alert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_key", nullable = false, unique = true, length = 128)
    private String eventKey;

    @Column(name = "entity_key", nullable = false, length = 32)
    private String entityKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "event_start", nullable = false)
    private Instant eventStart;

    @Column(name = "event_end")
    private Instant eventEnd;

    private double depth;
    private double confidence;

    @Column(nullable = false, length = 16)
    private String severity;

    @Column(nullable = false, length = 500)
    private String message;

    protected Alert() {
    }

    public Alert(String eventKey, String entityKey, Instant createdAt, Instant eventStart, Instant eventEnd,
                 double depth, double confidence, String severity, String message) {
        this.eventKey = eventKey;
        this.entityKey = entityKey;
        this.createdAt = createdAt;
        this.eventStart = eventStart;
        this.eventEnd = eventEnd;
        this.depth = depth;
        this.confidence = confidence;
        this.severity = severity;
        this.message = message;
    }

    /**
     * Оновлює межі й оцінки, якщо подія ще триває.
     *
     * @param end        новий кінець
     * @param depth      глибина
     * @param confidence достовірність
     */
    public void update(Instant end, double depth, double confidence) {
        this.eventEnd = end;
        this.depth = Math.max(this.depth, depth);
        this.confidence = Math.max(this.confidence, confidence);
    }

    public Long getId() { return id; }
    public String getEventKey() { return eventKey; }
    public String getEntityKey() { return entityKey; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getEventStart() { return eventStart; }
    public Instant getEventEnd() { return eventEnd; }
    public double getDepth() { return depth; }
    public double getConfidence() { return confidence; }
    public String getSeverity() { return severity; }
    public String getMessage() { return message; }
}
