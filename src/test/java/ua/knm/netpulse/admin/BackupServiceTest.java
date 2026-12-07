package ua.knm.netpulse.admin;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import ua.knm.netpulse.config.NetPulseProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;

class BackupServiceTest {

    private static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");

    private static JdbcDataSource h2File(Path dir) {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:file:" + dir.resolve("db/netpulse").toAbsolutePath() + ";MODE=PostgreSQL");
        ds.setUser("sa");
        return ds;
    }

    private static NetPulseProperties.Backup cfg(Path dir, int keep) {
        NetPulseProperties.Backup b = new NetPulseProperties.Backup();
        b.setDir(dir.toString());
        b.setKeep(keep);
        return b;
    }

    @Test
    void createsZipNamedInKyivTimeAndKeepsOnlyNewest(@TempDir Path tmp) throws IOException {
        JdbcDataSource ds = h2File(tmp);
        new JdbcTemplate(ds).execute("CREATE TABLE t(id INT); INSERT INTO t VALUES (1)");
        Path dir = tmp.resolve("backup");
        // 2026-12-07 01:30 UTC = 03:30 у Києві (UTC+2)
        Clock clock = Clock.fixed(Instant.parse("2026-12-07T01:30:00Z"), ZoneOffset.UTC);
        BackupService svc = new BackupService(ds, cfg(dir, 2), KYIV, clock);

        assertThat(svc.supported()).isTrue();
        var first = svc.create();
        assertThat(first.name()).isEqualTo("netpulse-2026-12-07-0330.zip");
        assertThat(first.sizeBytes()).isPositive();
        try (ZipFile zip = new ZipFile(dir.resolve(first.name()).toFile())) {
            assertThat(zip.stream().map(e -> e.getName())).anyMatch(n -> n.endsWith(".mv.db"));
        }
        Files.setLastModifiedTime(dir.resolve(first.name()), FileTime.from(Instant.parse("2026-12-05T00:00:00Z")));

        var second = svc.create();
        assertThat(second.name()).isEqualTo("netpulse-2026-12-07-0330-2.zip");
        Files.setLastModifiedTime(dir.resolve(second.name()), FileTime.from(Instant.parse("2026-12-06T00:00:00Z")));
        var third = svc.create();

        // keep = 2: найстаріша копія видалена
        assertThat(svc.list()).extracting(BackupService.BackupFile::name)
                .containsExactly(third.name(), second.name());
        assertThat(Files.exists(dir.resolve(first.name()))).isFalse();
        // Сторонні файли в каталозі не чіпаються й не показуються
        Files.writeString(dir.resolve("notes.txt"), "x");
        svc.create();
        assertThat(Files.exists(dir.resolve("notes.txt"))).isTrue();
        assertThat(svc.list()).hasSize(2);
    }

    @Test
    void findRejectsForeignNamesAndPathTraversal(@TempDir Path tmp) throws IOException {
        Path dir = tmp.resolve("backup");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("netpulse-2026-12-07-0330.zip"), "zip");
        Files.writeString(tmp.resolve("secret.zip"), "x");
        BackupService svc = new BackupService(h2File(tmp), cfg(dir, 5), KYIV, Clock.systemUTC());
        assertThat(svc.find("netpulse-2026-12-07-0330.zip")).isPresent();
        assertThat(svc.find("netpulse-2026-12-07-0331.zip")).isEmpty();
        assertThat(svc.find("../secret.zip")).isEmpty();
        assertThat(svc.find(null)).isEmpty();
    }

    @Test
    void listIsEmptyWithoutDirectoryAndScheduledRespectsDisabled(@TempDir Path tmp) {
        Path dir = tmp.resolve("none");
        NetPulseProperties.Backup c = cfg(dir, 5);
        c.setEnabled(false);
        BackupService svc = new BackupService(h2File(tmp), c, KYIV, Clock.systemUTC());
        assertThat(svc.list()).isEmpty();
        svc.scheduled();
        assertThat(Files.exists(dir)).isFalse();
        c.setEnabled(true);
        svc.scheduled();
        assertThat(svc.list()).hasSize(1);
    }
}
