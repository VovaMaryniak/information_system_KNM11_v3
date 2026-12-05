package ua.knm.netpulse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Зміна стану зонда: подія підключення/відключення з вбудованого вимірювання 7000
 * або періодичний знімок статусу з {@code /probes/}.
 */
@Entity
@Table(name = "probe_status_event")
public class ProbeStatusEvent {

    /** Походження запису. */
    public static final String ORIGIN_CONNECTION_LOG = "MSM7000";
    /** Знімок статусу, зроблений системою. */
    public static final String ORIGIN_SNAPSHOT = "SNAPSHOT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "probe_id", nullable = false)
    private Long probeId;

    @Column(nullable = false)
    private Instant ts;

    @Column(nullable = false)
    private boolean connected;

    @Column(nullable = false, length = 16)
    private String origin;

    protected ProbeStatusEvent() {
    }

    public ProbeStatusEvent(Long probeId, Instant ts, boolean connected, String origin) {
        this.probeId = probeId;
        this.ts = ts;
        this.connected = connected;
        this.origin = origin;
    }

    public Long getId() { return id; }
    public Long getProbeId() { return probeId; }
    public Instant getTs() { return ts; }
    public boolean isConnected() { return connected; }
    public String getOrigin() { return origin; }
}
