package ua.knm.netpulse.ui;

/**
 * Рівень впевненості в збої для звичайного користувача (замість числа 0..1).
 */
public enum ConfidenceLevel {
    /** Висока. */
    HIGH("high"),
    /** Середня. */
    MEDIUM("medium"),
    /** Низька. */
    LOW("low");

    private final String key;

    ConfidenceLevel(String key) {
        this.key = key;
    }

    /** @return короткий ключ ({@code high}, {@code medium}, {@code low}) */
    public String key() {
        return key;
    }

    /** @return ключ повідомлення з назвою рівня */
    public String messageKey() {
        return "confidence." + key;
    }
}
