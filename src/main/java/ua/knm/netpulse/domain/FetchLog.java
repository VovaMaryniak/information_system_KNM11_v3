package ua.knm.netpulse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Журнал запусків збору даних (один запис на запуск колектора).
 */
@Entity
@Table(name = "fetch_log")
public class FetchLog {

    /** Стан завершення запуску. */
    public enum Status { RUNNING, OK, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String collector;

    @Column(nullable = false, length = 16)
    private String mode;

    @Column(name = "window_from")
    private Instant windowFrom;

    @Column(name = "window_to")
    private Instant windowTo;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(nullable = false, length = 16)
    private String status;

    private int requests;
    private int records;

    @Column(length = 2000)
    private String message;

    protected FetchLog() {
    }

    public FetchLog(String collector, String mode, Instant windowFrom, Instant windowTo, Instant startedAt) {
        this.collector = collector;
        this.mode = mode;
        this.windowFrom = windowFrom;
        this.windowTo = windowTo;
        this.startedAt = startedAt;
        this.status = Status.RUNNING.name();
    }

    /**
     * Позначає запуск завершеним.
     *
     * @param status   результат
     * @param requests кількість HTTP-запитів
     * @param records  кількість збережених записів
     * @param message  повідомлення (помилка або підсумок)
     */
    public void finish(Status status, int requests, int records, String message) {
        this.status = status.name();
        this.requests = requests;
        this.records = records;
        this.finishedAt = Instant.now();
        this.message = message == null ? null : message.substring(0, Math.min(message.length(), 1990));
    }

    public Long getId() { return id; }
    public String getCollector() { return collector; }
    public String getMode() { return mode; }
    public Instant getWindowFrom() { return windowFrom; }
    public Instant getWindowTo() { return windowTo; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public String getStatus() { return status; }
    public int getRequests() { return requests; }
    public int getRecords() { return records; }
    public String getMessage() { return message; }
}
