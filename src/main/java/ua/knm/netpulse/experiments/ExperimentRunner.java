package ua.knm.netpulse.experiments;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.knm.netpulse.detection.SeriesView;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.domain.Source;
import ua.knm.netpulse.fusion.EventFusionStrategy;
import ua.knm.netpulse.fusion.EventView;
import ua.knm.netpulse.fusion.FusedEvent;
import ua.knm.netpulse.fusion.FusionFactory;
import ua.knm.netpulse.fusion.IntervalMath;
import ua.knm.netpulse.fusion.WeightedFusion;
import ua.knm.netpulse.normalizer.SeasonalBaseline;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Дослідницька частина: порівняння 4 методів виявлення × 3 методів злиття на реальних
 * даних (еталон — події IODA + ручний список), аналіз чутливості, внесок джерел,
 * локальні збої за зондами Atlas, синтетичний тест і кейс-стаді. Результати — CSV і PNG.
 */
public class ExperimentRunner {

    private static final Logger log = LoggerFactory.getLogger(ExperimentRunner.class);

    /**
     * Параметри запуску.
     *
     * @param detectors          методи виявлення
     * @param fusions            методи злиття
     * @param out                каталог результатів
     * @param seed               seed синтетичного тесту
     * @param synthetic          чи виконувати синтетичний тест
     * @param sensitivity        чи виконувати аналіз чутливості
     * @param manualGroundTruth  CSV ручного еталону
     * @param tolerance          допуск зіставлення подій
     * @param weightedThreshold  поріг зваженого злиття; NaN — калібрувати разом із вагами
     *                           на першій половині періоду (максимум F1)
     */
    public record Config(List<String> detectors, List<String> fusions, Path out, long seed, boolean synthetic,
                         boolean sensitivity, Path manualGroundTruth, Duration tolerance, double weightedThreshold) {
    }

    private final Config cfg;
    private final EventMetrics metrics;
    private final StringBuilder report = new StringBuilder();
    /** Поріг зваженого злиття для кожного детектора (заданий або відкалібрований). */
    private final Map<String, Double> thresholds = new LinkedHashMap<>();

    public ExperimentRunner(Config cfg) {
        this.cfg = cfg;
        this.metrics = new EventMetrics(cfg.tolerance());
    }

    private String mainDetector() {
        return cfg.detectors().contains("robust-z") ? "robust-z" : cfg.detectors().get(0);
    }

    /**
     * Виконує всі експерименти.
     *
     * @param snap знімок
     * @return каталог результатів
     */
    public Path run(Snapshot snap) {
        try {
            Files.createDirectories(cfg.out());
            Instant evalFrom = snap.from().plus(Duration.ofDays(7));
            if (!evalFrom.isBefore(snap.to().minus(Duration.ofDays(1)))) {
                evalFrom = snap.from().plus(Duration.between(snap.from(), snap.to()).dividedBy(2));
            }
            Instant evalTo = snap.to();
            Instant mid = evalFrom.plus(Duration.between(evalFrom, evalTo).dividedBy(2));
            final Instant ef = evalFrom;
            List<Interval> gt = new ArrayList<>(GroundTruth.fromIoda(snap));
            GroundTruth.manual(cfg.manualGroundTruth()).stream()
                    .filter(i -> !i.start().isBefore(snap.from()) && i.start().isBefore(evalTo)).forEach(gt::add);
            writeIntervals(cfg.out().resolve("ground_truth.csv"), gt);
            report.append("# Результати експериментів UA-NetPulse\n\n")
                    .append("Знімок: `").append(snap.name()).append("`, дані ").append(snap.from()).append(" – ").append(snap.to())
                    .append("; період оцінювання ").append(evalFrom).append(" – ").append(evalTo)
                    .append(" (перші 7 днів — історія для базового рівня).\n\n")
                    .append("Рядів: ").append(snap.series().size()).append("; еталонних подій: ").append(gt.size())
                    .append(" (IODA: ").append(gt.stream().filter(g -> g.origin().equals("ioda-native")).count())
                    .append(", ручні: ").append(gt.stream().filter(g -> g.origin().equals("manual")).count())
                    .append("); допуск зіставлення ±").append(cfg.tolerance().toMinutes()).append(" хв.\n\n");
            log.info("Experiments: {} series, {} ground-truth events, evaluation {} – {}", snap.series().size(), gt.size(), evalFrom, evalTo);

            DetectionRunner runner = new DetectionRunner(snap);
            Map<String, List<EventView>> events = new LinkedHashMap<>();
            Map<String, List<FusedEvent>> clusters = new LinkedHashMap<>();
            for (String d : cfg.detectors()) {
                long t0 = System.currentTimeMillis();
                events.put(d, runner.detect(d, null, snap.series().values(), ef));
                clusters.put(d, DetectionRunner.clusterer().cluster(events.get(d)));
                log.info("Detector {}: {} source events, {} clusters ({} ms)", d, events.get(d).size(), clusters.get(d).size(),
                        System.currentTimeMillis() - t0);
            }
            Map<String, Map<Source, Double>> weights = new LinkedHashMap<>();
            for (String d : cfg.detectors()) {
                weights.put(d, estimateWeights(clusters.get(d), gt, ef, mid));
                thresholds.put(d, Double.isNaN(cfg.weightedThreshold())
                        ? calibrateThreshold(clusters.get(d), weights.get(d), gt, ef, mid)
                        : cfg.weightedThreshold());
            }
            writeWeights(weights);
            Map<String, Map<String, List<FusedEvent>>> selected = summary(clusters, weights, gt, ef, mid, evalTo);
            sourceContribution(clusters.get(mainDetector()), gt, ef, evalTo);
            atlasLocal(events.get(mainDetector()), runner, gt);
            if (cfg.sensitivity()) {
                sensitivity(runner, snap, weights, gt, ef, evalTo);
            }
            if (cfg.synthetic()) {
                synthetic(runner, snap, selected, gt, weights, ef, evalTo);
            }
            caseStudies(snap, gt, events.get(mainDetector()), selected, ef);
            Files.writeString(cfg.out().resolve("summary.md"), report.toString(), StandardCharsets.UTF_8);
            log.info("Experiment results written to {}", cfg.out().toAbsolutePath());
            return cfg.out();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------------- зведена таблиця 4 × 3 ----------------

    private Map<String, Map<String, List<FusedEvent>>> summary(Map<String, List<FusedEvent>> clusters,
                                                               Map<String, Map<Source, Double>> weights, List<Interval> gt,
                                                               Instant from, Instant mid, Instant to) throws IOException {
        StringBuilder csv = new StringBuilder("detector,fusion,period," + MetricsResult.csvHeader() + "\n");
        StringBuilder md = new StringBuilder("## 1. Зведена таблиця: 4 методи виявлення × 3 методи злиття\n\n"
                + "| Детектор | Злиття | Подій | P | R | F1 | Затримка, хв (медіана) | IoU | Хибні/тиждень | F1 (тест. половина) |\n"
                + "|---|---|---|---|---|---|---|---|---|---|\n");
        Map<String, Map<String, List<FusedEvent>>> selected = new LinkedHashMap<>();
        Map<String, List<Number>> f1 = new LinkedHashMap<>();
        Map<String, List<Number>> prec = new LinkedHashMap<>();
        Map<String, List<Number>> rec = new LinkedHashMap<>();
        for (String fu : cfg.fusions()) {
            f1.put(fu, new ArrayList<>());
            prec.put(fu, new ArrayList<>());
            rec.put(fu, new ArrayList<>());
        }
        for (String d : cfg.detectors()) {
            for (String fu : cfg.fusions()) {
                EventFusionStrategy s = FusionFactory.create(fu, weights.get(d), thresholds.get(d));
                List<FusedEvent> sel = s.select(clusters.get(d));
                selected.computeIfAbsent(d, k -> new LinkedHashMap<>()).put(fu, sel);
                List<Interval> pred = DetectionRunner.intervals(sel, d + "+" + fu);
                MetricsResult all = metrics.evaluate(pred, gt, from, to);
                MetricsResult test = metrics.evaluate(pred, gt, mid, to);
                csv.append(d).append(',').append(fu).append(",full,").append(all.csv()).append('\n');
                csv.append(d).append(',').append(fu).append(",test,").append(test.csv()).append('\n');
                md.append(String.format(Locale.ROOT, "| %s | %s | %d | %.3f | %.3f | %.3f | %s | %.3f | %.1f | %.3f |%n", d, fu,
                        all.predicted(), all.precision(), all.recall(), all.f1(), fmt(all.medianDelayMinutes()), all.meanIou(),
                        all.falseAlarmsPerWeek(), test.f1()));
                f1.get(fu).add(all.f1());
                prec.get(fu).add(all.precision());
                rec.get(fu).add(all.recall());
            }
        }
        Files.writeString(cfg.out().resolve("summary.csv"), csv.toString(), StandardCharsets.UTF_8);
        Charts.bars(cfg.out().resolve("summary_f1.png"), "F1 на рівні подій (еталон: IODA + ручний список)", "F1", cfg.detectors(), cast(f1));
        Charts.bars(cfg.out().resolve("summary_precision.png"), "Precision", "Precision", cfg.detectors(), cast(prec));
        Charts.bars(cfg.out().resolve("summary_recall.png"), "Recall", "Recall", cfg.detectors(), cast(rec));
        report.append(md).append("\nГрафіки: `summary_f1.png`, `summary_precision.png`, `summary_recall.png`. "
                + "Ваги та поріг зваженого злиття оцінені на першій половині періоду (`weights.csv`), F1 тест. половини — на другій.\n\n");
        return selected;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<String, List<? extends Number>> cast(Map<String, List<Number>> m) {
        return (Map) m;
    }

    private static String fmt(double v) {
        return Double.isNaN(v) ? "—" : String.format(Locale.ROOT, "%.0f", v);
    }

    /**
     * Ваги джерел = precision подій, які бачить лише це джерело (кластери з подій одного джерела),
     * на калібрувальному періоді.
     */
    Map<Source, Double> estimateWeights(List<FusedEvent> clusters, List<Interval> gt, Instant from, Instant to) {
        Map<Source, Double> w = new EnumMap<>(Source.class);
        for (Source s : List.of(Source.IODA, Source.ATLAS, Source.RIPESTAT)) {
            List<EventView> only = clusters.stream().flatMap(c -> c.members().stream()).filter(e -> e.source() == s).toList();
            List<Interval> pred = DetectionRunner.intervals(DetectionRunner.clusterer().cluster(only), s.name());
            MetricsResult m = metrics.evaluate(pred, gt, from, to);
            w.put(s, m.predicted() == 0 ? 0.5 : Math.max(0.05, Math.min(0.95, m.precision())));
        }
        return w;
    }

    /**
     * Підбирає поріг noisy-OR, що максимізує F1 на калібрувальному періоді. Кандидати —
     * усі досяжні значення P (вони дискретні: залежать лише від набору джерел кластера).
     * За рівного F1 обирається вищий поріг.
     */
    double calibrateThreshold(List<FusedEvent> clusters, Map<Source, Double> w, List<Interval> gt, Instant from, Instant to) {
        WeightedFusion probe = new WeightedFusion(w, 0);
        java.util.TreeSet<Double> candidates = new java.util.TreeSet<>(java.util.Comparator.reverseOrder());
        clusters.forEach(c -> candidates.add(Math.round(probe.probability(c) * 1e6) / 1e6));
        double best = cfg.weightedThreshold();
        double bestF1 = -1;
        for (double t : candidates) {
            List<FusedEvent> sel = new WeightedFusion(w, t - 1e-9).select(clusters);
            double f1 = metrics.evaluate(DetectionRunner.intervals(sel, "calib"), gt, from, to).f1();
            if (f1 > bestF1) {
                bestF1 = f1;
                best = t;
            }
        }
        return Double.isNaN(best) ? 0.75 : best;
    }

    private void writeWeights(Map<String, Map<Source, Double>> weights) throws IOException {
        StringBuilder sb = new StringBuilder("detector,source,weight\n");
        thresholds.forEach((d, t) -> sb.append(d).append(",THRESHOLD,").append(String.format(Locale.ROOT, "%.4f", t)).append('\n'));
        weights.forEach((d, m) -> m.forEach((s, v) -> sb.append(d).append(',').append(s).append(',')
                .append(String.format(Locale.ROOT, "%.4f", v)).append('\n')));
        Files.writeString(cfg.out().resolve("weights.csv"), sb.toString(), StandardCharsets.UTF_8);
    }

    // ---------------- внесок джерел ----------------

    private void sourceContribution(List<FusedEvent> clusters, List<Interval> gt, Instant from, Instant to) throws IOException {
        List<EventView> all = clusters.stream().flatMap(c -> c.members().stream()).toList();
        List<Source> srcs = List.of(Source.IODA, Source.ATLAS, Source.RIPESTAT);
        StringBuilder csv = new StringBuilder("sources," + MetricsResult.csvHeader() + "\n");
        StringBuilder md = new StringBuilder("## 2. Внесок джерел у Recall (детектор " + mainDetector() + ", злиття union)\n\n"
                + "| Джерела | Подій | P | R | F1 |\n|---|---|---|---|---|\n");
        List<String> cats = new ArrayList<>();
        List<Number> recalls = new ArrayList<>();
        for (int mask = 1; mask < 8; mask++) {
            Set<Source> subset = EnumSet.noneOf(Source.class);
            for (int i = 0; i < 3; i++) {
                if ((mask & (1 << i)) != 0) {
                    subset.add(srcs.get(i));
                }
            }
            List<EventView> ev = all.stream().filter(e -> subset.contains(e.source())).toList();
            MetricsResult m = metrics.evaluate(DetectionRunner.intervals(DetectionRunner.clusterer().cluster(ev), "subset"), gt, from, to);
            String name = subset.stream().map(Enum::name).collect(Collectors.joining("+"));
            csv.append(name).append(',').append(m.csv()).append('\n');
            md.append(String.format(Locale.ROOT, "| %s | %d | %.3f | %.3f | %.3f |%n", name, m.predicted(), m.precision(), m.recall(), m.f1()));
            cats.add(name);
            recalls.add(m.recall());
        }
        // унікальні події: еталонні, виявлені лише одним джерелом; кластери лише з одного джерела
        Map<Source, List<Interval>> perSource = new EnumMap<>(Source.class);
        for (Source s : srcs) {
            perSource.put(s, DetectionRunner.intervals(DetectionRunner.clusterer()
                    .cluster(all.stream().filter(e -> e.source() == s).toList()), s.name()));
        }
        md.append("\n| Джерело | Еталонні події, виявлені лише ним | Кластери лише з цього джерела | Усього кластерів з джерелом |\n|---|---|---|---|\n");
        StringBuilder uq = new StringBuilder("source,unique_truth_detected,single_source_clusters,clusters_with_source\n");
        for (Source s : srcs) {
            long uniqueTruth = gt.stream().filter(g -> inside(g, from, to))
                    .filter(g -> perSource.get(s).stream().anyMatch(p -> metrics.match(p, g)))
                    .filter(g -> srcs.stream().filter(o -> o != s).noneMatch(o -> perSource.get(o).stream().anyMatch(p -> metrics.match(p, g))))
                    .count();
            long single = clusters.stream().filter(c -> inside(c.start(), from, to) && c.sources().equals(EnumSet.of(s))).count();
            long with = clusters.stream().filter(c -> inside(c.start(), from, to) && c.sources().contains(s)).count();
            uq.append(s).append(',').append(uniqueTruth).append(',').append(single).append(',').append(with).append('\n');
            md.append("| ").append(s).append(" | ").append(uniqueTruth).append(" | ").append(single).append(" | ").append(with).append(" |\n");
        }
        Files.writeString(cfg.out().resolve("source_contribution.csv"), csv.toString(), StandardCharsets.UTF_8);
        Files.writeString(cfg.out().resolve("source_unique.csv"), uq.toString(), StandardCharsets.UTF_8);
        Charts.bars(cfg.out().resolve("source_contribution.png"), "Recall залежно від набору джерел", "Recall", cats,
                Map.of("Recall", recalls));
        report.append(md).append("\nГрафік: `source_contribution.png`.\n\n");
    }

    private static boolean inside(Interval i, Instant from, Instant to) {
        return inside(i.start(), from, to);
    }

    private static boolean inside(Instant t, Instant from, Instant to) {
        return !t.isBefore(from) && t.isBefore(to);
    }

    // ---------------- локальні збої за зондами Atlas ----------------

    private void atlasLocal(List<EventView> events, DetectionRunner runner, List<Interval> gt) throws IOException {
        Map<String, List<EventView>> atlas = events.stream()
                .filter(e -> e.signal().equals(SignalType.ATLAS_ONLINE.key()) && e.entityKey().startsWith("UA-"))
                .collect(Collectors.groupingBy(EventView::entityKey, java.util.TreeMap::new, Collectors.toList()));
        List<EventView> ioda = events.stream().filter(e -> e.source() == Source.IODA).toList();
        StringBuilder csv = new StringBuilder("region,probes,atlas_events,confirmed_by_ioda,atlas_only,atlas_only_multi_probe\n");
        StringBuilder md = new StringBuilder("## 3. Чи бачать зонди Atlas локальні (обласні) збої, невидимі в агрегатах IODA\n\n"
                + "Подія Atlas (`atlas.online`, детектор " + mainDetector() + ") вважається підтвердженою, якщо в тій самій області "
                + "± допуск є подія будь-якого сигналу IODA або подія з еталону IODA.\n\n"
                + "| Область | Зондів | Подій Atlas | Підтверджено IODA | Лише Atlas | Лише Atlas, ≥2 зонди |\n|---|---|---|---|---|---|\n");
        List<String> cats = new ArrayList<>();
        List<Number> conf = new ArrayList<>();
        List<Number> only = new ArrayList<>();
        int[] tot = new int[4];
        for (Map.Entry<String, List<EventView>> e : atlas.entrySet()) {
            int c = 0;
            int o = 0;
            int om = 0;
            for (EventView a : e.getValue()) {
                boolean confirmed = ioda.stream().anyMatch(i -> i.entityKey().equals(a.entityKey())
                        && IntervalMath.overlaps(i.start(), i.end(), a.start(), a.end(), cfg.tolerance()))
                        || gt.stream().anyMatch(g -> g.entity().equals(a.entityKey())
                        && IntervalMath.overlaps(g.start(), g.end(), a.start(), a.end(), cfg.tolerance()));
                if (confirmed) {
                    c++;
                } else {
                    o++;
                    if (a.probesOffline() >= 2) {
                        om++;
                    }
                }
            }
            long probes = runner.probeCount(e.getKey());
            csv.append(e.getKey()).append(',').append(probes).append(',').append(e.getValue().size()).append(',').append(c).append(',')
                    .append(o).append(',').append(om).append('\n');
            md.append("| ").append(e.getKey()).append(" | ").append(probes).append(" | ").append(e.getValue().size()).append(" | ")
                    .append(c).append(" | ").append(o).append(" | ").append(om).append(" |\n");
            cats.add(e.getKey());
            conf.add(c);
            only.add(o);
            tot[0] += e.getValue().size();
            tot[1] += c;
            tot[2] += o;
            tot[3] += om;
        }
        md.append("| **Усього** | | ").append(tot[0]).append(" | ").append(tot[1]).append(" | ").append(tot[2]).append(" | ")
                .append(tot[3]).append(" |\n");
        Files.writeString(cfg.out().resolve("atlas_local.csv"), csv.toString(), StandardCharsets.UTF_8);
        if (!cats.isEmpty()) {
            Map<String, List<? extends Number>> s = new LinkedHashMap<>();
            s.put("підтверджено IODA", conf);
            s.put("лише Atlas", only);
            Charts.bars(cfg.out().resolve("atlas_local.png"), "Події Atlas по областях", "кількість", cats, s);
        }
        report.append(md).append("\nГрафік: `atlas_local.png`.\n\n");
    }

    // ---------------- аналіз чутливості ----------------

    private void sensitivity(DetectionRunner runner, Snapshot snap, Map<String, Map<Source, Double>> weights, List<Interval> gt,
                             Instant from, Instant to) throws IOException {
        Map<String, double[]> grid = new LinkedHashMap<>();
        grid.put("threshold.k", new double[]{0.5, 0.6, 0.7, 0.8, 0.9});
        grid.put("threshold.days", new double[]{3, 5, 7, 14});
        grid.put("robust-z.z", new double[]{2, 3, 4, 5, 6});
        grid.put("cusum.h", new double[]{0.3, 0.6, 1.0, 2.0});
        grid.put("cusum.drift", new double[]{0.04, 0.08, 0.15});
        grid.put("stl.z", new double[]{3, 4, 5, 6, 8});
        StringBuilder csv = new StringBuilder("detector,parameter,value,fusion," + MetricsResult.csvHeader() + "\n");
        StringBuilder md = new StringBuilder("## 4. Аналіз чутливості (злиття majority)\n\n| Параметр | Значення | P | R | F1 | Хибні/тиждень |\n|---|---|---|---|---|---|\n");
        for (Map.Entry<String, double[]> g : grid.entrySet()) {
            String det = g.getKey().substring(0, g.getKey().indexOf('.'));
            if (!cfg.detectors().contains(det)) {
                continue;
            }
            double[] xs = g.getValue();
            double[] p = new double[xs.length];
            double[] r = new double[xs.length];
            double[] f = new double[xs.length];
            for (int i = 0; i < xs.length; i++) {
                List<EventView> ev = runner.detect(det, Map.of(g.getKey(), xs[i]), snap.series().values(), from);
                List<FusedEvent> sel = FusionFactory.create("majority", weights.get(det), thresholds.get(det))
                        .select(DetectionRunner.clusterer().cluster(ev));
                MetricsResult m = metrics.evaluate(DetectionRunner.intervals(sel, det), gt, from, to);
                csv.append(det).append(',').append(g.getKey()).append(',').append(xs[i]).append(",majority,").append(m.csv()).append('\n');
                md.append(String.format(Locale.ROOT, "| %s | %s | %.3f | %.3f | %.3f | %.1f |%n", g.getKey(), xs[i], m.precision(),
                        m.recall(), m.f1(), m.falseAlarmsPerWeek()));
                p[i] = m.precision();
                r[i] = m.recall();
                f[i] = m.f1();
                log.info("Sensitivity {}={}: F1={}", g.getKey(), xs[i], String.format(Locale.ROOT, "%.3f", m.f1()));
            }
            Map<String, double[]> s = new LinkedHashMap<>();
            s.put("Precision", p);
            s.put("Recall", r);
            s.put("F1", f);
            Charts.lines(cfg.out().resolve("sensitivity_" + g.getKey().replace('.', '_') + ".png"),
                    "Чутливість: " + g.getKey(), g.getKey(), "метрика", xs, s);
        }
        Files.writeString(cfg.out().resolve("sensitivity.csv"), csv.toString(), StandardCharsets.UTF_8);
        report.append(md).append("\nГрафіки: `sensitivity_*.png`.\n\n");
    }

    // ---------------- синтетичний тест ----------------

    private void synthetic(DetectionRunner runner, Snapshot snap, Map<String, Map<String, List<FusedEvent>>> cleanSelected,
                           List<Interval> gt, Map<String, Map<Source, Double>> weights, Instant from, Instant to) throws IOException {
        List<Interval> avoid = new ArrayList<>(gt);
        cleanSelected.values().forEach(m -> m.getOrDefault("union", List.of())
                .forEach(c -> avoid.add(new Interval(c.entityKey(), c.start(), c.end(), "clean", ""))));
        SyntheticInjector.Result inj = new SyntheticInjector(cfg.seed(), 6).inject(snap.series(), from, avoid);
        writeIntervals(cfg.out().resolve("synthetic_injected.csv"), inj.injected());
        double[][] depthBuckets = {{0.1, 0.3}, {0.3, 0.5}, {0.5, 0.7}, {0.7, 0.9}};
        double[][] durBuckets = {{0, 30}, {30, 120}, {120, 361}};
        StringBuilder csv = new StringBuilder("detector,fusion," + MetricsResult.csvHeader() + "\n");
        StringBuilder bucketCsv = new StringBuilder("detector,fusion,kind,bucket,injected,detected,recall\n");
        StringBuilder md = new StringBuilder("## 5. Синтетичний тест (seed=" + cfg.seed() + ", вбудовано " + inj.injected().size()
                + " падінь: глибина 10–90%, тривалість 10 хв – 6 год)\n\n"
                + "Передбачення, що збігаються з реальними подіями «чистого» прогону, не враховуються ні як TP, ні як хибні тривоги. "
                + "Падіння тривалістю 10 хв (1 слот) не виявляються за побудовою: мінімальна довжина інтервалу — 2 слоти.\n\n"
                + "| Детектор | Злиття | P | R | F1 | Затримка, хв | IoU |\n|---|---|---|---|---|---|---|\n");
        Map<String, double[]> byDepth = new LinkedHashMap<>();
        Map<String, double[]> byDur = new LinkedHashMap<>();
        for (String d : cfg.detectors()) {
            List<FusedEvent> cl = DetectionRunner.clusterer().cluster(runner.detect(d, null, inj.series().values(), from));
            for (String fu : cfg.fusions()) {
                List<FusedEvent> sel = FusionFactory.create(fu, weights.get(d), thresholds.get(d)).select(cl);
                List<Interval> pred = DetectionRunner.intervals(sel, d);
                List<Interval> ignore = new ArrayList<>(gt);
                ignore.addAll(DetectionRunner.intervals(cleanSelected.get(d).get(fu), "clean"));
                MetricsResult m = metrics.evaluate(pred, inj.injected(), from, to, ignore);
                csv.append(d).append(',').append(fu).append(',').append(m.csv()).append('\n');
                md.append(String.format(Locale.ROOT, "| %s | %s | %.3f | %.3f | %.3f | %s | %.3f |%n", d, fu, m.precision(), m.recall(),
                        m.f1(), fmt(m.medianDelayMinutes()), m.meanIou()));
                double[] rd = new double[depthBuckets.length];
                for (int b = 0; b < depthBuckets.length; b++) {
                    rd[b] = bucketRecall(inj, pred, 0, depthBuckets[b], d, fu, "depth", bucketCsv);
                }
                double[] rt = new double[durBuckets.length];
                for (int b = 0; b < durBuckets.length; b++) {
                    rt[b] = bucketRecall(inj, pred, 1, durBuckets[b], d, fu, "duration_min", bucketCsv);
                }
                if ("majority".equals(fu) || cfg.fusions().size() == 1) {
                    byDepth.put(d, rd);
                    byDur.put(d, rt);
                }
            }
        }
        Files.writeString(cfg.out().resolve("synthetic_summary.csv"), csv.toString(), StandardCharsets.UTF_8);
        Files.writeString(cfg.out().resolve("synthetic_buckets.csv"), bucketCsv.toString(), StandardCharsets.UTF_8);
        Charts.lines(cfg.out().resolve("synthetic_recall_by_depth.png"), "Синтетичний тест: Recall vs глибина падіння",
                "глибина (середина інтервалу)", "Recall", new double[]{0.2, 0.4, 0.6, 0.8}, byDepth);
        Charts.lines(cfg.out().resolve("synthetic_recall_by_duration.png"), "Синтетичний тест: Recall vs тривалість",
                "тривалість, хв (середина інтервалу)", "Recall", new double[]{20, 75, 240}, byDur);
        report.append(md).append("\nГрафіки: `synthetic_recall_by_depth.png`, `synthetic_recall_by_duration.png` (злиття majority).\n\n");
    }

    private double bucketRecall(SyntheticInjector.Result inj, List<Interval> pred, int paramIdx, double[] bucket, String d, String fu,
                                String kind, StringBuilder csv) {
        List<Interval> in = inj.injected().stream().filter(i -> {
            double v = inj.params().get(i)[paramIdx];
            return v >= bucket[0] && v < bucket[1];
        }).toList();
        long det = in.stream().filter(g -> pred.stream().anyMatch(p -> metrics.match(p, g))).count();
        double r = in.isEmpty() ? Double.NaN : (double) det / in.size();
        csv.append(d).append(',').append(fu).append(',').append(kind).append(',').append(bucket[0]).append('-').append(bucket[1])
                .append(',').append(in.size()).append(',').append(det).append(',').append(String.format(Locale.ROOT, "%.4f", r)).append('\n');
        return Double.isNaN(r) ? 0 : r;
    }

    // ---------------- кейс-стаді ----------------

    private void caseStudies(Snapshot snap, List<Interval> gt, List<EventView> events, Map<String, Map<String, List<FusedEvent>>> selected,
                             Instant from) throws IOException {
        List<Interval> candidates = new ArrayList<>(gt.stream().filter(g -> g.origin().equals("manual") && !g.start().isBefore(from)).toList());
        gt.stream().filter(g -> g.origin().equals("ioda-native") && !g.start().isBefore(from))
                .sorted(Comparator.comparingInt((Interval g) -> -g.note().split("\\+").length)
                        .thenComparing(g -> -g.duration().toMinutes()))
                .forEach(candidates::add);
        Set<String> used = new LinkedHashSet<>();
        List<Interval> chosen = new ArrayList<>();
        for (Interval c : candidates) {
            if (chosen.size() >= 3) {
                break;
            }
            boolean sameIncident = chosen.stream().anyMatch(x -> IntervalMath.overlaps(x.start(), x.end(), c.start(), c.end(),
                    Duration.ofHours(12)));
            if (!sameIncident && used.add(c.entity())) {
                chosen.add(c); // різні сутності й різні інциденти (±12 год)
            }
        }
        StringBuilder md = new StringBuilder("## 6. Кейс-стаді\n\nОбрано інциденти з еталонного списку (спершу ручні, далі події IODA, "
                + "підтверджені найбільшою кількістю сигналів; різні області та інциденти, що не перетинаються в часі).\n\n");
        SeasonalBaseline baseline = SeasonalBaseline.standard();
        int n = 0;
        for (Interval inc : chosen) {
            n++;
            Duration pad = Duration.ofMinutes(Math.max(360, inc.duration().toMinutes()));
            Instant a = inc.start().minus(pad);
            Instant b = inc.end().plus(pad);
            Map<String, List<Object[]>> series = new LinkedHashMap<>();
            for (SeriesView s : snap.series().values()) {
                if (!s.entityKey().equals(inc.entity()) || !s.signal().detectable()) {
                    continue;
                }
                double[] h = s.health();
                double[] norm = SeasonalBaseline.normalize(h, baseline.median(h));
                List<Object[]> pts = new ArrayList<>();
                for (int i = Math.max(0, s.indexOf(a)); i < Math.min(h.length, s.indexOf(b)); i++) {
                    if (!Double.isNaN(norm[i])) {
                        pts.add(new Object[]{Date.from(s.timeAt(i)), Math.min(2.0, norm[i])});
                    }
                }
                series.put(s.signal().label(), pts);
            }
            Path png = cfg.out().resolve("case_" + n + "_" + inc.entity() + ".png");
            Charts.timeSeries(png, "Кейс " + n + ": " + inc.entity() + " " + inc.start() + " – " + inc.end(), series,
                    Date.from(inc.start()), Date.from(inc.end()));
            StringBuilder csv = new StringBuilder("source,signal,start,end,delay_min,depth\n");
            List<EventView> det = events.stream().filter(e -> e.entityKey().equals(inc.entity())
                    && IntervalMath.overlaps(e.start(), e.end(), inc.start(), inc.end(), cfg.tolerance()))
                    .sorted(Comparator.comparing(EventView::start)).toList();
            md.append("### Кейс ").append(n).append(": ").append(inc.entity()).append(", ").append(inc.start()).append(" – ")
                    .append(inc.end()).append(" (").append(inc.duration().toMinutes()).append(" хв; еталон: ").append(inc.origin())
                    .append(" ").append(inc.note()).append(")\n\n");
            if (det.isEmpty()) {
                md.append("Детектор ").append(mainDetector()).append(" не виявив подій у жодному сигналі.\n\n");
            } else {
                md.append("| Джерело | Сигнал | Початок | Затримка від еталону, хв | Глибина |\n|---|---|---|---|---|\n");
                for (EventView e : det) {
                    long delay = Duration.between(inc.start(), e.start()).toMinutes();
                    csv.append(e.source()).append(',').append(e.signal()).append(',').append(e.start()).append(',').append(e.end())
                            .append(',').append(delay).append(',').append(String.format(Locale.ROOT, "%.3f", e.depth())).append('\n');
                    md.append(String.format(Locale.ROOT, "| %s | %s | %s | %d | %.0f%% |%n", e.source(), e.signal(), e.start(), delay,
                            e.depth() * 100));
                }
            }
            for (String fu : cfg.fusions()) {
                boolean found = selected.get(mainDetector()).get(fu).stream().anyMatch(c -> c.entityKey().equals(inc.entity())
                        && IntervalMath.overlaps(c.start(), c.end(), inc.start(), inc.end(), cfg.tolerance()));
                md.append("\n- ").append(mainDetector()).append(" + ").append(fu).append(": ").append(found ? "виявлено" : "не виявлено");
            }
            md.append("\n\nГрафік: `").append(png.getFileName()).append("`\n\n");
            Files.writeString(cfg.out().resolve("case_" + n + "_" + inc.entity() + ".csv"), csv.toString(), StandardCharsets.UTF_8);
        }
        report.append(md);
    }

    private static void writeIntervals(Path file, List<Interval> list) throws IOException {
        StringBuilder sb = new StringBuilder("entity,start,end,duration_min,origin,note\n");
        for (Interval i : list) {
            sb.append(i.entity()).append(',').append(i.start()).append(',').append(i.end()).append(',')
                    .append(i.duration().toMinutes()).append(',').append(i.origin()).append(',')
                    .append(i.note().replace(',', ';')).append('\n');
        }
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }
}
