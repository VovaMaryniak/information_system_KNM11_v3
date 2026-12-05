package ua.knm.netpulse.detection;

/**
 * Інтервал аномалії в індексах сітки.
 *
 * @param start    перший аномальний слот (включно)
 * @param end      слот після останнього аномального (виключно)
 * @param depth    глибина падіння 0..1 ({@code 1 - min(v / expected)})
 * @param minValue мінімальне значення в інтервалі
 * @param expected очікуване («звичайне») значення в точці мінімуму
 * @param score    оцінка детектора (z-score, накопичена сума тощо)
 */
public record Anomaly(int start, int end, double depth, double minValue, double expected, double score) {

    /** @return тривалість у слотах */
    public int length() {
        return end - start;
    }
}
