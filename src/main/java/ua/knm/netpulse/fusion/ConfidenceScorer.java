package ua.knm.netpulse.fusion;

/**
 * Оцінка достовірності узгодженої події (0..1):
 * <pre>
 * C = 0.40·min(1, N_src/3) + 0.15·min(1, N_sig/4) + 0.25·D
 *   + 0.10·min(1, ln(1+T)/ln(1+360)) + 0.10·min(1, P/3)
 * </pre>
 * де N_src — кількість незалежних джерел, N_sig — кількість сигналів, D — глибина падіння,
 * T — тривалість у хвилинах, P — кількість відключених зондів Atlas.
 */
public final class ConfidenceScorer {

    private ConfidenceScorer() {
    }

    /**
     * @param e кластер подій
     * @return достовірність 0..1
     */
    public static double score(FusedEvent e) {
        return score(e.sources().size(), e.signals().size(), e.depth(), e.duration().toMinutes(), e.probesOffline());
    }

    /**
     * @return достовірність 0..1
     */
    public static double score(int sources, int signals, double depth, long minutes, int probesOffline) {
        double src = Math.min(1.0, sources / 3.0);
        double sig = Math.min(1.0, signals / 4.0);
        double dep = Math.max(0, Math.min(1, depth));
        double dur = Math.min(1.0, Math.log1p(Math.max(0, minutes)) / Math.log1p(360));
        double prb = Math.min(1.0, probesOffline / 3.0);
        double c = 0.40 * src + 0.15 * sig + 0.25 * dep + 0.10 * dur + 0.10 * prb;
        return Math.round(c * 1000) / 1000.0;
    }
}
