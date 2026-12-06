package ua.knm.netpulse.ui;

/**
 * Статус стану зв’язку для звичайного користувача. Визначається за індексом стану 0–100
 * з порогами {@code netpulse.ui.status-*} (див. {@link HumanFormatter#status(Double)}).
 */
public enum HealthStatus {
    /** Зв’язок як зазвичай. */
    OK("ok", 1),
    /** Гірше, ніж зазвичай. */
    DEGRADED("degraded", 2),
    /** Значна частина мережі без зв’язку. */
    SERIOUS("serious", 3),
    /** Зв’язку майже немає. */
    DOWN("down", 4),
    /** Немає свіжих даних. */
    NO_DATA("nodata", 0);

    private final String key;
    private final int severity;

    HealthStatus(String key, int severity) {
        this.key = key;
        this.severity = severity;
    }

    /** @return короткий ключ для CSS і API ({@code ok}, {@code degraded}, …) */
    public String key() {
        return key;
    }

    /** @return ключ повідомлення з назвою статусу */
    public String messageKey() {
        return "status." + key;
    }

    /** @return серйозність для сортування: більше — гірше; «немає даних» — 0 */
    public int severity() {
        return severity;
    }
}
