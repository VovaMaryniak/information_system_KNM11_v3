package ua.knm.netpulse.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import ua.knm.netpulse.domain.Source;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Сховище часових рядів (таблиця {@code signal_point}) на JDBC з пакетним upsert:
 * повторне завантаження того самого слоту оновлює значення, а не створює дублікат.
 */
@Repository
public class SignalStore {

    private static final Logger log = LoggerFactory.getLogger(SignalStore.class);
    private static final int BATCH = 2000;

    private final JdbcTemplate jdbc;
    private final boolean postgres;

    public SignalStore(JdbcTemplate jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.postgres = detectPostgres(dataSource);
    }

    private static boolean detectPostgres(DataSource ds) {
        try (Connection c = ds.getConnection()) {
            return c.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres");
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot detect database type", e);
        }
    }

    private static OffsetDateTime odt(Instant i) {
        return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    /**
     * Пакетний upsert точок.
     *
     * @param rows точки
     * @return кількість оброблених точок
     */
    public int upsert(List<SignalPointRow> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        String sql = postgres
                ? "INSERT INTO signal_point (entity_key, signal, ts, source, val, filled) VALUES (?,?,?,?,?,?) "
                + "ON CONFLICT (entity_key, signal, ts) DO UPDATE SET val = EXCLUDED.val, filled = EXCLUDED.filled, source = EXCLUDED.source"
                : "MERGE INTO signal_point (entity_key, signal, ts, source, val, filled) KEY (entity_key, signal, ts) VALUES (?,?,?,?,?,?)";
        for (int i = 0; i < rows.size(); i += BATCH) {
            List<SignalPointRow> chunk = rows.subList(i, Math.min(rows.size(), i + BATCH));
            jdbc.batchUpdate(sql, chunk, chunk.size(), (ps, r) -> {
                ps.setString(1, r.entityKey());
                ps.setString(2, r.signal());
                ps.setObject(3, odt(r.ts()));
                ps.setString(4, r.source().name());
                ps.setDouble(5, r.value());
                ps.setBoolean(6, r.filled());
            });
        }
        log.debug("Upserted {} signal points", rows.size());
        return rows.size();
    }

    /**
     * Завантажує ряд одного сигналу сутності.
     *
     * @return точки, впорядковані за часом
     */
    public List<SignalPointRow> load(String entityKey, String signal, Instant from, Instant to) {
        return jdbc.query("SELECT entity_key, signal, ts, source, val, filled FROM signal_point "
                        + "WHERE entity_key = ? AND signal = ? AND ts >= ? AND ts < ? ORDER BY ts",
                (rs, n) -> new SignalPointRow(rs.getString(1), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class).toInstant(), Source.valueOf(rs.getString(4)),
                        rs.getDouble(5), rs.getBoolean(6)),
                entityKey, signal, odt(from), odt(to));
    }

    /**
     * Завантажує всі точки у вікні, згруповані за (сутність, сигнал).
     *
     * @return карта «entity|signal» → точки
     */
    public Map<String, List<SignalPointRow>> loadAll(Instant from, Instant to) {
        Map<String, List<SignalPointRow>> out = new LinkedHashMap<>();
        jdbc.query("SELECT entity_key, signal, ts, source, val, filled FROM signal_point "
                        + "WHERE ts >= ? AND ts < ? ORDER BY entity_key, signal, ts",
                rs -> {
                    SignalPointRow r = new SignalPointRow(rs.getString(1), rs.getString(2),
                            rs.getObject(3, OffsetDateTime.class).toInstant(), Source.valueOf(rs.getString(4)),
                            rs.getDouble(5), rs.getBoolean(6));
                    out.computeIfAbsent(r.entityKey() + "|" + r.signal(), k -> new ArrayList<>()).add(r);
                },
                odt(from), odt(to));
        return out;
    }

    /**
     * Значення всіх сигналів у заданому слоті (для «програвача» історії і поточного стану).
     *
     * @param ts слот
     * @return список точок
     */
    public List<SignalPointRow> loadSlot(Instant ts) {
        return jdbc.query("SELECT entity_key, signal, ts, source, val, filled FROM signal_point WHERE ts = ?",
                (rs, n) -> new SignalPointRow(rs.getString(1), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class).toInstant(), Source.valueOf(rs.getString(4)),
                        rs.getDouble(5), rs.getBoolean(6)),
                odt(ts));
    }

    /**
     * Точки в довільному наборі слотів (для швидкого обчислення сезонного базового рівня).
     *
     * @param slots слоти
     * @return точки
     */
    public List<SignalPointRow> loadSlots(java.util.Collection<Instant> slots) {
        if (slots.isEmpty()) {
            return List.of();
        }
        String in = String.join(",", java.util.Collections.nCopies(slots.size(), "?"));
        Object[] args = slots.stream().map(SignalStore::odt).toArray();
        return jdbc.query("SELECT entity_key, signal, ts, source, val, filled FROM signal_point WHERE ts IN (" + in + ")",
                (rs, n) -> new SignalPointRow(rs.getString(1), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class).toInstant(), Source.valueOf(rs.getString(4)),
                        rs.getDouble(5), rs.getBoolean(6)), args);
    }

    /** @return час останньої точки або null */
    public Instant latestTs() {
        OffsetDateTime t = jdbc.queryForObject("SELECT MAX(ts) FROM signal_point", OffsetDateTime.class);
        return t == null ? null : t.toInstant();
    }

    /** @return час останньої точки сигналу або null */
    public Instant latestTs(String signal) {
        OffsetDateTime t = jdbc.queryForObject("SELECT MAX(ts) FROM signal_point WHERE signal = ?", OffsetDateTime.class, signal);
        return t == null ? null : t.toInstant();
    }

    /** @return загальна кількість точок */
    public long count() {
        Long c = jdbc.queryForObject("SELECT COUNT(*) FROM signal_point", Long.class);
        return c == null ? 0 : c;
    }

    /**
     * Перелік наявних рядів (сутність, сигнал) у вікні.
     *
     * @return пари [entityKey, signal]
     */
    public List<String[]> listSeries(Instant from, Instant to) {
        return jdbc.query("SELECT DISTINCT entity_key, signal FROM signal_point WHERE ts >= ? AND ts < ?",
                (rs, n) -> new String[]{rs.getString(1), rs.getString(2)}, odt(from), odt(to));
    }
}
