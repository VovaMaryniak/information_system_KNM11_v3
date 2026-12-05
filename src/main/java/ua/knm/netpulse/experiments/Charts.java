package ua.knm.netpulse.experiments;

import org.knowm.xchart.BitmapEncoder;
import org.knowm.xchart.CategoryChart;
import org.knowm.xchart.CategoryChartBuilder;
import org.knowm.xchart.XYChart;
import org.knowm.xchart.XYChartBuilder;
import org.knowm.xchart.XYSeries;
import org.knowm.xchart.style.Styler;
import org.knowm.xchart.style.markers.SeriesMarkers;

import java.awt.Color;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Побудова графіків експериментів (XChart → PNG).
 */
public final class Charts {

    private Charts() {
    }

    /**
     * Групова стовпчикова діаграма.
     *
     * @param file       PNG
     * @param title      заголовок
     * @param yTitle     підпис осі Y
     * @param categories категорії (вісь X)
     * @param series     назва серії → значення для категорій
     */
    public static void bars(Path file, String title, String yTitle, List<String> categories, Map<String, List<? extends Number>> series) {
        CategoryChart c = new CategoryChartBuilder().width(1000).height(560).title(title).xAxisTitle("").yAxisTitle(yTitle).build();
        c.getStyler().setLegendPosition(Styler.LegendPosition.OutsideE);
        c.getStyler().setChartBackgroundColor(Color.WHITE);
        c.getStyler().setAvailableSpaceFill(0.8);
        series.forEach((name, values) -> c.addSeries(name, categories, values));
        save(c, file);
    }

    /**
     * Лінійний графік за числовою віссю X.
     *
     * @param file   PNG
     * @param title  заголовок
     * @param xTitle підпис осі X
     * @param yTitle підпис осі Y
     * @param x      значення X
     * @param series назва → значення Y
     */
    public static void lines(Path file, String title, String xTitle, String yTitle, double[] x, Map<String, double[]> series) {
        XYChart c = new XYChartBuilder().width(1000).height(560).title(title).xAxisTitle(xTitle).yAxisTitle(yTitle).build();
        c.getStyler().setLegendPosition(Styler.LegendPosition.OutsideE);
        c.getStyler().setChartBackgroundColor(Color.WHITE);
        series.forEach((name, y) -> c.addSeries(name, x, y).setMarker(SeriesMarkers.CIRCLE));
        save(c, file);
    }

    /**
     * Часові ряди з виділеним інтервалом події.
     *
     * @param file   PNG
     * @param title  заголовок
     * @param series назва → (час, значення)
     * @param start  початок події
     * @param end    кінець події
     */
    public static void timeSeries(Path file, String title, Map<String, List<Object[]>> series, Date start, Date end) {
        XYChart c = new XYChartBuilder().width(1200).height(600).title(title).xAxisTitle("час (UTC)")
                .yAxisTitle("значення / звичайний рівень").build();
        c.getStyler().setLegendPosition(Styler.LegendPosition.OutsideS);
        c.getStyler().setChartBackgroundColor(Color.WHITE);
        c.getStyler().setDatePattern("dd.MM HH:mm");
        c.getStyler().setMarkerSize(0);
        series.forEach((name, pts) -> {
            if (pts.isEmpty()) {
                return;
            }
            List<Date> xs = pts.stream().map(p -> (Date) p[0]).toList();
            List<Double> ys = pts.stream().map(p -> (Double) p[1]).toList();
            c.addSeries(name, xs, ys).setMarker(SeriesMarkers.NONE);
        });
        XYSeries band = c.addSeries("інтервал події", List.of(start, start, end, end), List.of(0.0, 1.3, 1.3, 0.0));
        band.setLineColor(new Color(215, 48, 39));
        band.setMarker(SeriesMarkers.NONE);
        save(c, file);
    }

    private static void save(org.knowm.xchart.internal.chartpart.Chart<?, ?> chart, Path file) {
        try {
            BitmapEncoder.saveBitmap(chart, file.toString(), BitmapEncoder.BitmapFormat.PNG);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot save chart " + file, e);
        }
    }
}
