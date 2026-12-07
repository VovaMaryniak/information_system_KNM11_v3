package ua.knm.netpulse.admin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import ua.knm.netpulse.config.NetPulseProperties;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Резервні копії бази даних H2 командою {@code BACKUP TO}: архів містить файл бази
 * ({@code netpulse.mv.db}); відновлення — розпакувати його в каталог бази при зупиненій системі.
 * Копія робиться щодня за розкладом і на вимогу адміністратора; зберігаються лише останні
 * {@code netpulse.backup.keep} копій. Для PostgreSQL копіювання виконується засобами СУБД (pg_dump).
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    /** Ім'я файлу копії: netpulse-РРРР-ММ-ДД-ГГХХ[-N].zip (час київський). */
    public static final Pattern NAME = Pattern.compile("netpulse-\\d{4}-\\d{2}-\\d{2}-\\d{4}(-\\d+)?\\.zip");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm");

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final NetPulseProperties.Backup cfg;
    private final ZoneId zone;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();

    @Autowired
    public BackupService(DataSource dataSource, NetPulseProperties props) {
        this(dataSource, props.getBackup(), ZoneId.of(props.getUi().getZone()), Clock.systemUTC());
    }

    BackupService(DataSource dataSource, NetPulseProperties.Backup cfg, ZoneId zone, Clock clock) {
        this.dataSource = dataSource;
        this.jdbc = new JdbcTemplate(dataSource);
        this.cfg = cfg;
        this.zone = zone;
        this.clock = clock;
    }

    public record BackupFile(String name, long sizeBytes, Instant createdAt) { }

    /** Чи підтримує поточна БД копіювання засобами системи (так — лише файлова H2; у пам'яті копіювати нічого). */
    public boolean supported() {
        try (Connection c = dataSource.getConnection()) {
            var md = c.getMetaData();
            return "H2".equalsIgnoreCase(md.getDatabaseProductName()) && !md.getURL().startsWith("jdbc:h2:mem:");
        } catch (SQLException e) {
            return false;
        }
    }

    public Path dir() {
        return Path.of(cfg.getDir()).toAbsolutePath().normalize();
    }

    /** Щоденна копія за розкладом {@code netpulse.backup.cron} (київський час). */
    @Scheduled(cron = "${netpulse.backup.cron:0 30 3 * * *}", zone = "${netpulse.ui.zone:Europe/Kyiv}")
    public void scheduled() {
        if (!cfg.isEnabled() || !supported()) {
            return;
        }
        try {
            BackupFile f = create();
            log.info("Scheduled backup created: {} ({} bytes)", f.name(), f.sizeBytes());
        } catch (RuntimeException e) {
            log.error("Scheduled backup failed", e);
        }
    }

    /** Створює копію зараз і видаляє зайві старі копії. */
    public BackupFile create() {
        if (!supported()) {
            throw new UnsupportedOperationException(
                    "Built-in backup works only with a file-based H2 database; for PostgreSQL use pg_dump (see README)");
        }
        if (!lock.tryLock()) {
            throw new IllegalStateException("A backup is already running");
        }
        try {
            Path dir = dir();
            Files.createDirectories(dir);
            Path target = freeName(dir, "netpulse-" + STAMP.format(clock.instant().atZone(zone)));
            long t0 = System.nanoTime();
            jdbc.execute("BACKUP TO '" + target.toString().replace("'", "''") + "'");
            log.info("Database backup {} written in {} ms", target.getFileName(), (System.nanoTime() - t0) / 1_000_000);
            prune();
            return describe(target);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            lock.unlock();
        }
    }

    /** Копії від найновішої до найстарішої. */
    public List<BackupFile> list() {
        Path dir = dir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> NAME.matcher(p.getFileName().toString()).matches())
                    .map(this::describe)
                    .sorted(Comparator.comparing(BackupFile::createdAt).thenComparing(BackupFile::name).reversed())
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Шлях до копії з таким ім'ям, лише якщо ім'я відповідає шаблону й файл існує. */
    public Optional<Path> find(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            return Optional.empty();
        }
        Path p = dir().resolve(name).normalize();
        return p.startsWith(dir()) && Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }

    void prune() {
        int keep = Math.max(1, cfg.getKeep());
        List<BackupFile> all = list();
        for (BackupFile old : all.subList(Math.min(keep, all.size()), all.size())) {
            try {
                Files.deleteIfExists(dir().resolve(old.name()));
                log.info("Old backup removed: {}", old.name());
            } catch (IOException e) {
                log.warn("Cannot remove old backup {}: {}", old.name(), e.getMessage());
            }
        }
    }

    private static Path freeName(Path dir, String base) {
        Path p = dir.resolve(base + ".zip");
        for (int i = 2; Files.exists(p); i++) {
            p = dir.resolve(base + "-" + i + ".zip");
        }
        return p;
    }

    private BackupFile describe(Path p) {
        try {
            return new BackupFile(p.getFileName().toString(), Files.size(p), Files.getLastModifiedTime(p).toInstant());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
