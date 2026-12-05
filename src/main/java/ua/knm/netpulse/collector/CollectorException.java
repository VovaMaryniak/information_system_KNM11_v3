package ua.knm.netpulse.collector;

/** Помилка під час звернення до зовнішнього джерела. */
public class CollectorException extends RuntimeException {
    public CollectorException(String message) {
        super(message);
    }

    public CollectorException(String message, Throwable cause) {
        super(message, cause);
    }
}
