package ua.knm.netpulse.domain;

/**
 * Незалежні джерела даних про стан інтернет-зв'язку.
 */
public enum Source {
    /** Internet Outage Detection and Analysis (Georgia Tech). */
    IODA,
    /** RIPE Atlas — фізичні зонди. */
    ATLAS,
    /** RIPEstat Data API — маршрутизація BGP. */
    RIPESTAT,
    /** Ручний еталонний список інцидентів. */
    MANUAL;

    /**
     * Розбір без урахування регістру.
     *
     * @param value назва джерела
     * @return джерело
     */
    public static Source parse(String value) {
        return Source.valueOf(value.trim().toUpperCase());
    }
}
