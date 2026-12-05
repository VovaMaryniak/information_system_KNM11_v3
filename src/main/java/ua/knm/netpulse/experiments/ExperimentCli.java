package ua.knm.netpulse.experiments;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import ua.knm.netpulse.NetPulseApplication;
import ua.knm.netpulse.detection.DetectorFactory;
import ua.knm.netpulse.fusion.FusionFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Командний рядок для відтворюваних експериментів.
 * <pre>
 * java -jar app.jar experiment --detectors=all --fusion=all --snapshot=data/snapshot-YYYY-MM-DD
 *      [--out=results] [--seed=42] [--synthetic=true] [--sensitivity=true]
 *      [--ground-truth=data/ground-truth/incidents.csv] [--tolerance=30]
 * java -jar app.jar snapshot [--out=data/snapshot-YYYY-MM-DD] [--days=90]
 * </pre>
 */
public final class ExperimentCli {

    private ExperimentCli() {
    }

    static Map<String, String> parse(String[] args) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String a : args) {
            if (a.startsWith("--")) {
                int i = a.indexOf('=');
                if (i > 0) {
                    m.put(a.substring(2, i), a.substring(i + 1));
                } else {
                    m.put(a.substring(2), "true");
                }
            }
        }
        return m;
    }

    /**
     * Запуск експериментів.
     *
     * @param args аргументи
     * @return код завершення
     */
    public static int run(String[] args) {
        System.setProperty("java.awt.headless", "true");
        Map<String, String> a = parse(args);
        String snap = a.get("snapshot");
        if (snap == null || !Files.isDirectory(Path.of(snap))) {
            System.err.println("Usage: experiment --snapshot=data/snapshot-YYYY-MM-DD [--detectors=all] [--fusion=all] [--out=results]");
            return 2;
        }
        ExperimentRunner.Config cfg = new ExperimentRunner.Config(
                DetectorFactory.parse(a.getOrDefault("detectors", "all")),
                FusionFactory.parse(a.getOrDefault("fusion", "all")),
                Path.of(a.getOrDefault("out", "results")),
                Long.parseLong(a.getOrDefault("seed", "42")),
                Boolean.parseBoolean(a.getOrDefault("synthetic", "true")),
                Boolean.parseBoolean(a.getOrDefault("sensitivity", "true")),
                Path.of(a.getOrDefault("ground-truth", "data/ground-truth/incidents.csv")),
                Duration.ofMinutes(Long.parseLong(a.getOrDefault("tolerance", "30"))),
                Double.parseDouble(a.getOrDefault("weighted-threshold", "0.75")));
        Path out = new ExperimentRunner(cfg).run(SnapshotIO.read(Path.of(snap)));
        System.out.println("Results: " + out.toAbsolutePath());
        return 0;
    }

    /**
     * Експорт знімка з БД (запускає контекст Spring без вебсервера і планувальника).
     *
     * @param args аргументи
     * @return код завершення
     */
    public static int exportSnapshot(String[] args) {
        Map<String, String> a = parse(args);
        Path out = Path.of(a.getOrDefault("out", SnapshotService.defaultDir().toString()));
        int days = Integer.parseInt(a.getOrDefault("days", "90"));
        String[] springArgs = a.containsKey("profile") ? new String[]{"--spring.profiles.active=" + a.get("profile")} : new String[0];
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(NetPulseApplication.class)
                .web(WebApplicationType.NONE)
                .properties("netpulse.scheduler.enabled=false")
                .run(springArgs)) {
            ctx.getBean(SnapshotService.class).export(out, days);
        }
        System.out.println("Snapshot: " + out.toAbsolutePath());
        return 0;
    }
}
