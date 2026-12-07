package ua.knm.netpulse.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Налаштування системи ({@code netpulse.*} в {@code application.yml}).
 */
@ConfigurationProperties(prefix = "netpulse")
public class NetPulseProperties {

    /** Код країни моніторингу. */
    private String country = "UA";
    /** Крок єдиної часової сітки. */
    private Duration grid = Duration.ofMinutes(10);
    /** Глибина історії при першому запуску. */
    private int historyDays = 90;
    /** Провайдери для моніторингу. */
    private List<ProviderConfig> providers = new ArrayList<>();
    private final Ioda ioda = new Ioda();
    private final Atlas atlas = new Atlas();
    private final RipeStat ripestat = new RipeStat();
    private final Scheduler scheduler = new Scheduler();
    private final Detection detection = new Detection();
    private final Alerts alerts = new Alerts();
    private final Ui ui = new Ui();
    private final Backup backup = new Backup();

    /** Провайдер з довідника. */
    public static class ProviderConfig {
        private int asn;
        private String name;
        private boolean major = true;

        public int getAsn() { return asn; }
        public void setAsn(int asn) { this.asn = asn; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public boolean isMajor() { return major; }
        public void setMajor(boolean major) { this.major = major; }
    }

    /** Спільні параметри HTTP-клієнта. */
    public static class Http {
        private String baseUrl;
        private boolean enabled = true;
        private Duration connectTimeout = Duration.ofSeconds(10);
        private Duration readTimeout = Duration.ofSeconds(60);
        /** Мінімальний інтервал між запитами (повага до rate limit). */
        private Duration minInterval = Duration.ofMillis(300);
        private int maxAttempts = 4;
        private Duration backoff = Duration.ofSeconds(2);

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public Duration getConnectTimeout() { return connectTimeout; }
        public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
        public Duration getReadTimeout() { return readTimeout; }
        public void setReadTimeout(Duration readTimeout) { this.readTimeout = readTimeout; }
        public Duration getMinInterval() { return minInterval; }
        public void setMinInterval(Duration minInterval) { this.minInterval = minInterval; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
        public Duration getBackoff() { return backoff; }
        public void setBackoff(Duration backoff) { this.backoff = backoff; }
    }

    /** IODA. */
    public static class Ioda extends Http {
        /** Розмір шматка при завантаженні історії. */
        private Duration chunk = Duration.ofDays(15);
        /** Чи збирати сигнали областей. */
        private boolean regions = true;

        public Ioda() { setBaseUrl("https://api.ioda.inetintel.cc.gatech.edu/v2"); }
        public Duration getChunk() { return chunk; }
        public void setChunk(Duration chunk) { this.chunk = chunk; }
        public boolean isRegions() { return regions; }
        public void setRegions(boolean regions) { this.regions = regions; }
    }

    /** RIPE Atlas. */
    public static class Atlas extends Http {
        /** Вбудоване вимірювання історії підключень зондів. */
        private long connectionMsm = 7000;
        /** Вбудоване вимірювання ping до k-root (IPv4). */
        private long pingMsm = 1001;
        /** Глибина історії результатів ping при першому запуску (обсяг даних великий). */
        private int pingHistoryDays = 3;
        /** Кількість зондів в одному запиті результатів. */
        private int probeBatch = 25;
        /** Довжина шматка часу для запиту результатів ping. */
        private Duration pingChunk = Duration.ofHours(6);

        public Atlas() { setBaseUrl("https://atlas.ripe.net/api/v2"); }
        public long getConnectionMsm() { return connectionMsm; }
        public void setConnectionMsm(long connectionMsm) { this.connectionMsm = connectionMsm; }
        public long getPingMsm() { return pingMsm; }
        public void setPingMsm(long pingMsm) { this.pingMsm = pingMsm; }
        public int getPingHistoryDays() { return pingHistoryDays; }
        public void setPingHistoryDays(int pingHistoryDays) { this.pingHistoryDays = pingHistoryDays; }
        public int getProbeBatch() { return probeBatch; }
        public void setProbeBatch(int probeBatch) { this.probeBatch = probeBatch; }
        public Duration getPingChunk() { return pingChunk; }
        public void setPingChunk(Duration pingChunk) { this.pingChunk = pingChunk; }
    }

    /** RIPEstat. */
    public static class RipeStat extends Http {
        /** Параметр {@code sourceapp}, який просить вказувати RIPE NCC. */
        private String sourceApp = "ua-netpulse";
        /** Шматок для bgp-update-activity (10-хв семпли). */
        private Duration updatesChunk = Duration.ofDays(3);
        /**
         * Глибина історії bgp-update-activity при backfill, діб. Сигнал не використовується
         * для виявлення, а API на довгих інтервалах часто відповідає 502/тайм-аутом.
         */
        private int updatesHistoryDays = 7;
        /** Мінімальна кількість full-feed пірів RIS, щоб префікс вважався видимим. */
        private int minPeers = 10;

        public RipeStat() { setBaseUrl("https://stat.ripe.net/data"); }
        public String getSourceApp() { return sourceApp; }
        public void setSourceApp(String sourceApp) { this.sourceApp = sourceApp; }
        public Duration getUpdatesChunk() { return updatesChunk; }
        public void setUpdatesChunk(Duration updatesChunk) { this.updatesChunk = updatesChunk; }
        public int getUpdatesHistoryDays() { return updatesHistoryDays; }
        public void setUpdatesHistoryDays(int updatesHistoryDays) { this.updatesHistoryDays = updatesHistoryDays; }
        public int getMinPeers() { return minPeers; }
        public void setMinPeers(int minPeers) { this.minPeers = minPeers; }
    }

    /** Розклад. */
    public static class Scheduler {
        private boolean enabled = true;
        private boolean backfill = true;
        private String iodaCron = "0 */10 * * * *";
        private String atlasCron = "0 2/10 * * * *";
        private String atlasPingCron = "0 5/30 * * * *";
        private String ripestatCron = "0 15/30 * * * *";
        /** Перекриття вікна інкрементального збору (дані джерел доїжджають із запізненням). */
        private Duration overlap = Duration.ofHours(3);

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isBackfill() { return backfill; }
        public void setBackfill(boolean backfill) { this.backfill = backfill; }
        public String getIodaCron() { return iodaCron; }
        public void setIodaCron(String iodaCron) { this.iodaCron = iodaCron; }
        public String getAtlasCron() { return atlasCron; }
        public void setAtlasCron(String atlasCron) { this.atlasCron = atlasCron; }
        public String getAtlasPingCron() { return atlasPingCron; }
        public void setAtlasPingCron(String atlasPingCron) { this.atlasPingCron = atlasPingCron; }
        public String getRipestatCron() { return ripestatCron; }
        public void setRipestatCron(String ripestatCron) { this.ripestatCron = ripestatCron; }
        public Duration getOverlap() { return overlap; }
        public void setOverlap(Duration overlap) { this.overlap = overlap; }
    }

    /** Виявлення та злиття. */
    public static class Detection {
        /** Детектор за замовчуванням для інтерфейсу. */
        private String defaultDetector = "robust-z";
        /** Стратегія злиття за замовчуванням для інтерфейсу. */
        private String defaultFusion = "majority";
        /** Скільки останніх днів перераховувати після кожного збору. */
        private int recomputeDays = 2;
        /** Допуск часу при злитті подій. */
        private Duration tolerance = Duration.ofMinutes(30);
        /** Мінімальний IoU для злиття (альтернатива допуску). */
        private double minIou = 0.1;
        /** Ваги джерел для зваженого злиття (історична точність). */
        private Map<String, Double> sourceWeights = new LinkedHashMap<>(Map.of("IODA", 0.8, "ATLAS", 0.55, "RIPESTAT", 0.7));
        /** Поріг зваженого злиття. */
        private double weightedThreshold = 0.75;
        /** Параметри детекторів, напр. {@code threshold.k=0.7}. */
        private Map<String, Double> params = new LinkedHashMap<>();

        public String getDefaultDetector() { return defaultDetector; }
        public void setDefaultDetector(String defaultDetector) { this.defaultDetector = defaultDetector; }
        public String getDefaultFusion() { return defaultFusion; }
        public void setDefaultFusion(String defaultFusion) { this.defaultFusion = defaultFusion; }
        public int getRecomputeDays() { return recomputeDays; }
        public void setRecomputeDays(int recomputeDays) { this.recomputeDays = recomputeDays; }
        public Duration getTolerance() { return tolerance; }
        public void setTolerance(Duration tolerance) { this.tolerance = tolerance; }
        public double getMinIou() { return minIou; }
        public void setMinIou(double minIou) { this.minIou = minIou; }
        public Map<String, Double> getSourceWeights() { return sourceWeights; }
        public void setSourceWeights(Map<String, Double> sourceWeights) { this.sourceWeights = sourceWeights; }
        public double getWeightedThreshold() { return weightedThreshold; }
        public void setWeightedThreshold(double weightedThreshold) { this.weightedThreshold = weightedThreshold; }
        public Map<String, Double> getParams() { return params; }
        public void setParams(Map<String, Double> params) { this.params = params; }
    }

    /** Сповіщення. */
    public static class Alerts {
        /** Мінімальна глибина падіння (0.3 = 30%). */
        private double minDepth = 0.3;
        /** Мінімальна достовірність. */
        private double minConfidence = 0.6;

        public double getMinDepth() { return minDepth; }
        public void setMinDepth(double minDepth) { this.minDepth = minDepth; }
        public double getMinConfidence() { return minConfidence; }
        public void setMinConfidence(double minConfidence) { this.minConfidence = minConfidence; }
    }

    /**
     * Налаштування інтерфейсу для звичайного користувача: пороги статусів
     * і рівнів впевненості, автооновлення.
     */
    public static class Ui {
        /** Індекс від цього значення — «Норма». */
        private double statusOk = 80;
        /** Індекс від цього значення — «Погіршення». */
        private double statusDegraded = 50;
        /** Індекс від цього значення — «Серйозний збій»; нижче — «Немає зв’язку». */
        private double statusSerious = 20;
        /** Впевненість від цього значення — «Висока». */
        private double confidenceHigh = 0.7;
        /** Впевненість від цього значення — «Середня»; нижче — «Низька». */
        private double confidenceMedium = 0.4;
        /** Мінімальна впевненість збою, щоб показувати його на сторінці «Що зараз». */
        private double publicMinConfidence = 0.4;
        /** Період автооновлення сторінки «Що зараз», с. */
        private int autoRefreshSeconds = 60;
        /** Часовий пояс для відображення часу. */
        private String zone = "Europe/Kyiv";
        /** Каталог із результатами експериментів, які показує сторінка «Для дослідника». */
        private String resultsDir = "results";

        public double getStatusOk() { return statusOk; }
        public void setStatusOk(double statusOk) { this.statusOk = statusOk; }
        public double getStatusDegraded() { return statusDegraded; }
        public void setStatusDegraded(double statusDegraded) { this.statusDegraded = statusDegraded; }
        public double getStatusSerious() { return statusSerious; }
        public void setStatusSerious(double statusSerious) { this.statusSerious = statusSerious; }
        public double getConfidenceHigh() { return confidenceHigh; }
        public void setConfidenceHigh(double confidenceHigh) { this.confidenceHigh = confidenceHigh; }
        public double getConfidenceMedium() { return confidenceMedium; }
        public void setConfidenceMedium(double confidenceMedium) { this.confidenceMedium = confidenceMedium; }
        public double getPublicMinConfidence() { return publicMinConfidence; }
        public void setPublicMinConfidence(double publicMinConfidence) { this.publicMinConfidence = publicMinConfidence; }
        public int getAutoRefreshSeconds() { return autoRefreshSeconds; }
        public void setAutoRefreshSeconds(int autoRefreshSeconds) { this.autoRefreshSeconds = autoRefreshSeconds; }
        public String getZone() { return zone; }
        public void setZone(String zone) { this.zone = zone; }
        public String getResultsDir() { return resultsDir; }
        public void setResultsDir(String resultsDir) { this.resultsDir = resultsDir; }
    }

    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public Duration getGrid() { return grid; }
    public void setGrid(Duration grid) { this.grid = grid; }
    public int getHistoryDays() { return historyDays; }
    public void setHistoryDays(int historyDays) { this.historyDays = historyDays; }
    public List<ProviderConfig> getProviders() { return providers; }
    public void setProviders(List<ProviderConfig> providers) { this.providers = providers; }
    public Ioda getIoda() { return ioda; }
    public Atlas getAtlas() { return atlas; }
    public RipeStat getRipestat() { return ripestat; }
    public Scheduler getScheduler() { return scheduler; }
    public Detection getDetection() { return detection; }
    public Alerts getAlerts() { return alerts; }
    public Ui getUi() { return ui; }
    public Backup getBackup() { return backup; }

    /** Резервні копії бази H2 (для PostgreSQL — засобами СУБД, pg_dump). */
    public static class Backup {
        private boolean enabled = true;
        private String dir = "data/backup";
        private String cron = "0 30 3 * * *";
        private int keep = 5;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getDir() { return dir; }
        public void setDir(String dir) { this.dir = dir; }
        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public int getKeep() { return keep; }
        public void setKeep(int keep) { this.keep = keep; }
    }
}
