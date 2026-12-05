package ua.knm.netpulse.experiments;

import ua.knm.netpulse.detection.SeriesView;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.normalizer.TimeSeriesAligner;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Читання і запис знімків даних (каталог {@code data/snapshot-YYYY-MM-DD}):
 * <ul>
 *   <li>{@code meta.properties} — межі періоду та крок сітки;</li>
 *   <li>{@code signals.csv.gz} — {@code entity,signal,ts,value} (ts — epoch секунди, сітка 10 хв);</li>
 *   <li>{@code native_events.csv} — події IODA {@code source,detector,entity,signal,start,end,score};</li>
 *   <li>{@code probes.csv} — {@code id,asn,region,lat,lon,status};</li>
 *   <li>{@code probe_events.csv} — {@code probe_id,ts,connected}.</li>
 * </ul>
 */
public final class SnapshotIO {

    private SnapshotIO() {
    }

    /** Потоковий запис знімка. */
    public static final class Writer implements AutoCloseable {
        private final Path dir;
        private final java.io.Writer signals;

        /**
         * @param dir каталог знімка (створюється)
         */
        public Writer(Path dir) throws IOException {
            this.dir = dir;
            Files.createDirectories(dir);
            this.signals = new BufferedWriter(new OutputStreamWriter(
                    new GZIPOutputStream(Files.newOutputStream(dir.resolve("signals.csv.gz"))), StandardCharsets.UTF_8));
            signals.write("entity,signal,ts,value\n");
        }

        /** Записує точку ряду. */
        public void signal(String entity, String signal, Instant ts, double value) throws IOException {
            signals.write(entity + "," + signal + "," + ts.getEpochSecond() + "," + value + "\n");
        }

        /** Записує текстовий файл. */
        public void file(String name, String content) throws IOException {
            Files.writeString(dir.resolve(name), content, StandardCharsets.UTF_8);
        }

        /** Записує метадані. */
        public void meta(String name, Instant from, Instant to, Duration grid) throws IOException {
            Properties p = new Properties();
            p.setProperty("name", name);
            p.setProperty("from", from.toString());
            p.setProperty("to", to.toString());
            p.setProperty("grid", grid.toString());
            try (java.io.Writer w = Files.newBufferedWriter(dir.resolve("meta.properties"), StandardCharsets.UTF_8)) {
                p.store(w, "UA-NetPulse snapshot");
            }
        }

        @Override
        public void close() throws IOException {
            signals.close();
        }
    }

    /**
     * Завантажує знімок.
     *
     * @param dir каталог
     * @return знімок
     */
    public static Snapshot read(Path dir) {
        try {
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(dir.resolve("meta.properties"), StandardCharsets.UTF_8)) {
                p.load(r);
            }
            Instant from = Instant.parse(p.getProperty("from"));
            Instant to = Instant.parse(p.getProperty("to"));
            Duration grid = Duration.parse(p.getProperty("grid", "PT10M"));
            Instant start = TimeSeriesAligner.floor(from, grid);
            int n = (int) (Duration.between(start, to).getSeconds() / grid.getSeconds());
            Map<String, double[]> arrays = new LinkedHashMap<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    new GZIPInputStream(Files.newInputStream(dir.resolve("signals.csv.gz"))), StandardCharsets.UTF_8))) {
                r.readLine();
                String line;
                while ((line = r.readLine()) != null) {
                    String[] c = line.split(",");
                    int idx = (int) ((Long.parseLong(c[2]) - start.getEpochSecond()) / grid.getSeconds());
                    if (idx < 0 || idx >= n) {
                        continue;
                    }
                    double[] a = arrays.computeIfAbsent(c[0] + "|" + c[1], k -> {
                        double[] x = new double[n];
                        Arrays.fill(x, Double.NaN);
                        return x;
                    });
                    a[idx] = Double.parseDouble(c[3]);
                }
            }
            Map<String, SeriesView> series = new LinkedHashMap<>();
            arrays.forEach((k, v) -> {
                String[] ks = k.split("\\|");
                SignalType.byKey(ks[1]).ifPresent(st -> series.put(k, new SeriesView(ks[0], st, start, grid, v)));
            });
            List<Interval> events = new ArrayList<>();
            for (String[] c : csv(dir.resolve("native_events.csv"))) {
                events.add(new Interval(c[2], Instant.ofEpochSecond(Long.parseLong(c[4])), Instant.ofEpochSecond(Long.parseLong(c[5])),
                        c[1], c[3]));
            }
            Map<Long, String[]> probes = new LinkedHashMap<>();
            for (String[] c : csv(dir.resolve("probes.csv"))) {
                probes.put(Long.parseLong(c[0]), new String[]{c[1], c[2]});
            }
            List<long[]> probeEvents = new ArrayList<>();
            for (String[] c : csv(dir.resolve("probe_events.csv"))) {
                probeEvents.add(new long[]{Long.parseLong(c[0]), Long.parseLong(c[1]), Long.parseLong(c[2])});
            }
            return new Snapshot(p.getProperty("name", dir.getFileName().toString()), from, to, grid, series, events, probes, probeEvents);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read snapshot " + dir, e);
        }
    }

    static List<String[]> csv(Path f) throws IOException {
        List<String[]> out = new ArrayList<>();
        if (!Files.exists(f)) {
            return out;
        }
        List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
        for (int i = 1; i < lines.size(); i++) {
            String l = lines.get(i).trim();
            if (!l.isEmpty() && !l.startsWith("#")) {
                out.add(l.split(",", -1));
            }
        }
        return out;
    }
}
