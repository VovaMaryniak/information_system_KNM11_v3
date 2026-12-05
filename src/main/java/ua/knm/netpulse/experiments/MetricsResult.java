package ua.knm.netpulse.experiments;

import java.util.Locale;

/**
 * Метрики рівня подій.
 *
 * @param predicted          кількість передбачених подій
 * @param groundTruth        кількість еталонних подій
 * @param truePositives      передбачені події, що збіглися з еталоном
 * @param detectedTruth      еталонні події, виявлені хоча б однією передбаченою
 * @param precision          TP / predicted
 * @param recall             detectedTruth / groundTruth
 * @param f1                 гармонійне середнє
 * @param medianDelayMinutes медіанна затримка виявлення (початок прогнозу − початок еталону), хв
 * @param meanIou            середній IoU меж зіставлених подій
 * @param falseAlarmsPerWeek хибні тривоги на тиждень
 */
public record MetricsResult(int predicted, int groundTruth, int truePositives, int detectedTruth, double precision,
                            double recall, double f1, double medianDelayMinutes, double meanIou, double falseAlarmsPerWeek) {

    /** @return заголовок CSV */
    public static String csvHeader() {
        return "predicted,ground_truth,tp,detected_truth,precision,recall,f1,median_delay_min,mean_iou,false_alarms_per_week";
    }

    /** @return рядок CSV */
    public String csv() {
        return String.format(Locale.ROOT, "%d,%d,%d,%d,%.4f,%.4f,%.4f,%.1f,%.4f,%.2f", predicted, groundTruth, truePositives,
                detectedTruth, precision, recall, f1, medianDelayMinutes, meanIou, falseAlarmsPerWeek);
    }
}
