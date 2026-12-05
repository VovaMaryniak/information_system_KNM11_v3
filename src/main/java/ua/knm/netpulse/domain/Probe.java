package ua.knm.netpulse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Зонд RIPE Atlas, прив'язаний до області (point-in-polygon) і провайдера (за ASN).
 */
@Entity
@Table(name = "probe")
public class Probe {

    @Id
    private Long id;

    @Column(name = "asn")
    private Integer asn;

    @Column(name = "region_key", length = 32)
    private String regionKey;

    private Double lat;
    private Double lon;

    @Column(length = 32)
    private String status;

    @Column(name = "status_since")
    private Instant statusSince;

    @Column(name = "last_connected")
    private Instant lastConnected;

    @Column(length = 255)
    private String description;

    private boolean anchor;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Probe() {
    }

    public Probe(Long id) {
        this.id = id;
    }

    /** @return true, якщо зонд зараз підключений */
    public boolean isOnline() {
        return "Connected".equalsIgnoreCase(status);
    }

    public Long getId() { return id; }
    public Integer getAsn() { return asn; }
    public void setAsn(Integer asn) { this.asn = asn; }
    public String getRegionKey() { return regionKey; }
    public void setRegionKey(String regionKey) { this.regionKey = regionKey; }
    public Double getLat() { return lat; }
    public void setLat(Double lat) { this.lat = lat; }
    public Double getLon() { return lon; }
    public void setLon(Double lon) { this.lon = lon; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getStatusSince() { return statusSince; }
    public void setStatusSince(Instant statusSince) { this.statusSince = statusSince; }
    public Instant getLastConnected() { return lastConnected; }
    public void setLastConnected(Instant lastConnected) { this.lastConnected = lastConnected; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public boolean isAnchor() { return anchor; }
    public void setAnchor(boolean anchor) { this.anchor = anchor; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
