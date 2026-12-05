package ua.knm.netpulse.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Об'єкт моніторингу (країна, область або провайдер/ASN) з єдиним канонічним ключем.
 * Ключі: {@code UA}, {@code UA-30} (ISO 3166-2:UA), {@code AS15895}.
 */
@Entity
@Table(name = "monitored_entity")
public class MonitoredEntity {

    @Id
    @Column(name = "entity_key", length = 32)
    private String key;

    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type", nullable = false, length = 16)
    private EntityType type;

    @Column(name = "name_uk", nullable = false)
    private String nameUk;

    @Column(name = "name_en")
    private String nameEn;

    @Column(name = "parent_key", length = 32)
    private String parentKey;

    @Column(name = "ioda_code", length = 32)
    private String iodaCode;

    @Column(name = "lat")
    private Double lat;

    @Column(name = "lon")
    private Double lon;

    @Column(name = "major")
    private boolean major;

    protected MonitoredEntity() {
    }

    public MonitoredEntity(String key, EntityType type, String nameUk, String nameEn, String parentKey) {
        this.key = key;
        this.type = type;
        this.nameUk = nameUk;
        this.nameEn = nameEn;
        this.parentKey = parentKey;
    }

    public String getKey() { return key; }
    public EntityType getType() { return type; }
    public String getNameUk() { return nameUk; }
    public void setNameUk(String nameUk) { this.nameUk = nameUk; }
    public String getNameEn() { return nameEn; }
    public void setNameEn(String nameEn) { this.nameEn = nameEn; }
    public String getParentKey() { return parentKey; }
    public String getIodaCode() { return iodaCode; }
    public void setIodaCode(String iodaCode) { this.iodaCode = iodaCode; }
    public Double getLat() { return lat; }
    public Double getLon() { return lon; }
    public void setCentroid(Double lat, Double lon) { this.lat = lat; this.lon = lon; }
    public boolean isMajor() { return major; }
    public void setMajor(boolean major) { this.major = major; }
}
