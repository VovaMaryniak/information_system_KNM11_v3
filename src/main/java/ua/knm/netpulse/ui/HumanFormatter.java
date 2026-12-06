package ua.knm.netpulse.ui;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.EntityType;
import ua.knm.netpulse.domain.Source;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Єдине місце, де технічні значення перетворюються на зрозумілий текст: статуси, рівні
 * впевненості, відсотки від норми, тривалості з правильними відмінками, час у Києві,
 * відносний час, назви сигналів і джерел, однореченнєвий опис збою.
 * <p>
 * Усі слова беруться з {@code messages_uk.properties}; тут лише правила: пороги,
 * округлення, вибір форми множини, місцевий відмінок назв територій.
 */
@Component
public class HumanFormatter {

    /** Українська локаль. */
    public static final Locale UK = Locale.forLanguageTag("uk");

    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("d MMMM", UK);
    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMMM yyyy", UK);
    private static final DateTimeFormatter HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm", UK);

    /** Місцевий відмінок для назв, які не відмінюються за загальним правилом. */
    private static final Map<String, String> LOCATIVE = Map.of(
            "UA", "Україні",
            "UA-30", "Києві",
            "UA-40", "Севастополі",
            "UA-43", "Автономній Республіці Крим");
    /** Короткі назви для переліків («Проблеми: Харківська, Київ»). */
    private static final Map<String, String> SHORT = Map.of(
            "UA-30", "Київ",
            "UA-40", "Севастополь",
            "UA-43", "Крим");

    private final MessageSource messages;
    private final NetPulseProperties.Ui ui;
    private final ZoneId zone;
    private final Clock clock;

    @Autowired
    public HumanFormatter(MessageSource messages, NetPulseProperties props) {
        this(messages, props, Clock.systemUTC());
    }

    /**
     * @param messages джерело текстів
     * @param props    налаштування (пороги, часовий пояс)
     * @param clock    годинник (для тестів)
     */
    public HumanFormatter(MessageSource messages, NetPulseProperties props, Clock clock) {
        this.messages = messages;
        this.ui = props.getUi();
        this.zone = ZoneId.of(ui.getZone());
        this.clock = clock;
    }

    /** @return часовий пояс відображення */
    public ZoneId zone() {
        return zone;
    }

    /** @return поточний момент за годинником форматера */
    public Instant now() {
        return clock.instant();
    }

    /**
     * Текст повідомлення з {@code messages_uk.properties}.
     *
     * @param key  ключ
     * @param args аргументи для {0}, {1}, …
     * @return текст (або сам ключ, якщо його немає)
     */
    public String msg(String key, Object... args) {
        return messages.getMessage(key, args.length == 0 ? null : args, key, UK);
    }

    // ------------------------------------------------------------------ статуси

    /**
     * Статус за індексом стану 0–100.
     *
     * @param index індекс (null або NaN — немає даних)
     * @return статус
     */
    public HealthStatus status(Double index) {
        if (index == null || index.isNaN()) {
            return HealthStatus.NO_DATA;
        }
        if (index >= ui.getStatusOk()) {
            return HealthStatus.OK;
        }
        if (index >= ui.getStatusDegraded()) {
            return HealthStatus.DEGRADED;
        }
        if (index >= ui.getStatusSerious()) {
            return HealthStatus.SERIOUS;
        }
        return HealthStatus.DOWN;
    }

    /**
     * Статус за глибиною падіння: падіння на 65 % відповідає індексу 35.
     *
     * @param depth глибина 0..1
     * @return статус
     */
    public HealthStatus statusForDrop(double depth) {
        HealthStatus s = status(100 * (1 - Math.max(0, Math.min(1, depth))));
        // Виявлений збій не може мати статус «Норма»: щонайменше «Погіршення»
        return s == HealthStatus.OK ? HealthStatus.DEGRADED : s;
    }

    /** @return назва статусу («Норма», «Погіршення», …) */
    public String label(HealthStatus s) {
        return msg(s.messageKey());
    }

    /**
     * Рівень впевненості.
     *
     * @param confidence 0..1
     * @return рівень
     */
    public ConfidenceLevel confidence(double confidence) {
        if (confidence >= ui.getConfidenceHigh()) {
            return ConfidenceLevel.HIGH;
        }
        if (confidence >= ui.getConfidenceMedium()) {
            return ConfidenceLevel.MEDIUM;
        }
        return ConfidenceLevel.LOW;
    }

    /** @return назва рівня («Висока», «Середня», «Низька») */
    public String label(ConfidenceLevel l) {
        return msg(l.messageKey());
    }

    /** @return підказка з відсотком впевненості */
    public String confidenceHint(double confidence) {
        return msg("confidence.hint", Math.round(confidence * 100));
    }

    // ------------------------------------------------------------------ множина

    /**
     * Форма множини української мови: 0 — «1 година», 1 — «2 години», 2 — «5 годин».
     *
     * @param n число
     * @return індекс форми
     */
    public static int pluralForm(long n) {
        long a = Math.abs(n);
        long m10 = a % 10;
        long m100 = a % 100;
        if (m10 == 1 && m100 != 11) {
            return 0;
        }
        if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) {
            return 1;
        }
        return 2;
    }

    /**
     * Слово в потрібній формі.
     *
     * @param n   число
     * @param key ключ без префікса {@code plural.} (наприклад, {@code hour})
     * @return «година», «години» або «годин»
     */
    public String plural(long n, String key) {
        String[] forms = msg("plural." + key).split(",");
        return forms[Math.min(pluralForm(n), forms.length - 1)].trim();
    }

    /** @return число зі словом: «5 годин», «21 датчик» */
    public String count(long n, String key) {
        return n + " " + plural(n, key);
    }

    // ------------------------------------------------------------------ тривалість

    /**
     * Коротка тривалість: «45 хв», «1 год 25 хв», «2 доби 3 год».
     *
     * @param minutes хвилини
     * @return текст
     */
    public String duration(long minutes) {
        if (minutes < 1) {
            return msg("duration.lessThanMinute");
        }
        long d = minutes / 1440;
        long h = minutes % 1440 / 60;
        long m = minutes % 60;
        String hs = msg("unit.hour.short");
        String ms = msg("unit.min.short");
        if (d > 0) {
            return h > 0 ? count(d, "day") + " " + h + " " + hs : count(d, "day");
        }
        if (h > 0) {
            return m > 0 ? h + " " + hs + " " + m + " " + ms : h + " " + hs;
        }
        return m + " " + ms;
    }

    /** @return тривалість між моментами */
    public String duration(Instant from, Instant to) {
        return duration(Math.max(0, Duration.between(from, to).toMinutes()));
    }

    /**
     * Тривалість повними словами: «1 година 25 хвилин», «2 доби 3 години».
     *
     * @param minutes хвилини
     * @return текст
     */
    public String durationWords(long minutes) {
        if (minutes < 1) {
            return msg("duration.lessThanMinute");
        }
        long d = minutes / 1440;
        long h = minutes % 1440 / 60;
        long m = minutes % 60;
        if (d > 0) {
            return h > 0 ? count(d, "day") + " " + count(h, "hour") : count(d, "day");
        }
        if (h > 0) {
            return m > 0 ? count(h, "hour") + " " + count(m, "minute") : count(h, "hour");
        }
        return count(m, "minute");
    }

    // ------------------------------------------------------------------ час

    /** @return «6 грудня, 14:35» (рік додається, якщо не поточний) */
    public String dateTime(Instant t) {
        if (t == null) {
            return "—";
        }
        ZonedDateTime z = t.atZone(zone);
        String date = z.getYear() == now().atZone(zone).getYear() ? DAY_MONTH.format(z) : DAY_MONTH_YEAR.format(z);
        return msg("time.dateTime", date, HOUR_MINUTE.format(z));
    }

    /** @return «14:35» за київським часом */
    public String time(Instant t) {
        return t == null ? "—" : HOUR_MINUTE.format(t.atZone(zone));
    }

    /** @return «6 грудня» */
    public String date(Instant t) {
        return t == null ? "—" : DAY_MONTH.format(t.atZone(zone));
    }

    private LocalDate day(Instant t) {
        return t.atZone(zone).toLocalDate();
    }

    /**
     * Відносний час: «щойно», «12 хв тому», «2 год тому», «сьогодні, 08:10», «вчора, 14:35»,
     * далі — повна дата.
     *
     * @param t момент
     * @return текст
     */
    public String relative(Instant t) {
        if (t == null) {
            return "—";
        }
        Instant now = now();
        Duration d = Duration.between(t, now);
        if (d.toSeconds() < 60) {
            return msg("time.justNow");
        }
        if (d.toMinutes() < 60) {
            return msg("time.minutesAgo", d.toMinutes());
        }
        if (d.toHours() < 6) {
            return msg("time.hoursAgo", d.toHours());
        }
        LocalDate today = day(now);
        if (day(t).equals(today)) {
            return msg("time.today", time(t));
        }
        if (day(t).equals(today.minusDays(1))) {
            return msg("time.yesterday", time(t));
        }
        return dateTime(t);
    }

    /**
     * Інтервал: «6 грудня, 14:10 – 16:35» або «6 грудня, 22:00 – 7 грудня, 02:00».
     *
     * @return текст
     */
    public String range(Instant from, Instant to) {
        String b = day(from).equals(day(to)) ? time(to) : dateTime(to);
        return msg("time.range", dateTime(from), b);
    }

    // ------------------------------------------------------------------ значення

    /** @return «42 %» (округлено до цілого) */
    public String percent(double value) {
        return msg("unit.percent", Math.round(value));
    }

    /**
     * Падіння як відсоток від норми.
     *
     * @param depth глибина 0..1
     * @return «−42 % від норми» або «у межах норми»
     */
    public String dropFromNormal(double depth) {
        long p = Math.round(depth * 100);
        return p < 1 ? msg("value.normal") : msg("value.dropFromNormal", p);
    }

    /** @return «64 % від норми» для відношення до звичайного рівня (1.0 — норма) */
    public String ofNormal(double ratio) {
        return msg("value.ofNormal", Math.round(ratio * 100));
    }

    /** @return «12 з 30 датчиків офлайн» */
    public String sensorsOffline(int offline, int total) {
        return msg("value.sensorsOffline", offline, total, plural(total, "sensor.gen"));
    }

    /** @return «99,4 % часу без збоїв» */
    public String availability(double pct) {
        return msg("value.availability", String.format(UK, "%.1f", Math.floor(pct * 10) / 10));
    }

    // ------------------------------------------------------------------ назви

    /** @return людська назва сигналу («Доступність мережі зі світу») */
    public String signalName(String signalKey) {
        return msg("signal." + signalKey);
    }

    /** @return пояснення сигналу */
    public String signalHint(String signalKey) {
        return msg("signal." + signalKey + ".hint");
    }

    /** @return людська назва джерела */
    public String sourceName(Source s) {
        return msg("source." + s.name());
    }

    /**
     * Місцевий відмінок із прийменником: «в Україні», «у Харківській області», «у Києві»,
     * «у мережі «Київстар»».
     *
     * @param key  ключ сутності
     * @param name назва
     * @return текст
     */
    public String locative(String key, String name) {
        if (EntityType.ofKey(key) == EntityType.ASN) {
            return msg("ranking.chart.provider", name);
        }
        String loc = LOCATIVE.get(key);
        if (loc == null) {
            loc = name.endsWith("ка область") ? name.substring(0, name.length() - "ка область".length()) + "кій області" : name;
        }
        return (startsWithVowel(loc) ? "в " : "у ") + loc;
    }

    private static boolean startsWithVowel(String s) {
        return !s.isEmpty() && "АЕЄИІЇОУЮЯаеєиіїоуюя".indexOf(s.charAt(0)) >= 0;
    }

    /** @return коротка назва для переліків: «Харківська», «Київ», «Крим» */
    public String shortName(String key, String name) {
        String s = SHORT.get(key);
        if (s != null) {
            return s;
        }
        return name.endsWith(" область") ? name.substring(0, name.length() - " область".length()) : name;
    }

    // ------------------------------------------------------------------ опис збою

    /**
     * Опис збою одним реченням, наприклад: «Київстар: зв’язок упав на 65 % з 14:10 до 16:35
     * (2 год 25 хв). Підтверджено 3 джерелами.»
     *
     * @param name          назва території чи провайдера
     * @param start         початок
     * @param end           кінець (останній аномальний слот)
     * @param depth         глибина 0..1
     * @param sources       кількість незалежних джерел
     * @param probesOffline датчиків офлайн
     * @param ongoing       чи триває збій
     * @return текст
     */
    public String outageSummary(String name, Instant start, Instant end, double depth, int sources, int probesOffline,
                                boolean ongoing) {
        long pct = Math.max(1, Math.round(depth * 100));
        boolean today = day(start).equals(day(now()));
        String from = today ? time(start) : dateTime(start);
        String text;
        if (ongoing) {
            text = msg("outage.summary.ongoing", name, pct, from, duration(start, now()));
        } else {
            String to = day(start).equals(day(end)) ? time(end) : dateTime(end);
            text = msg("outage.summary.finished", name, pct, from, to, duration(start, end));
        }
        text += " " + (sources <= 1 ? msg("outage.summary.sources.one")
                : msg("outage.summary.sources.many", sources, plural(sources, "source.instr")));
        if (probesOffline > 0) {
            text += " " + msg("outage.summary.sensors", count(probesOffline, "sensor"));
        }
        return text;
    }

    /**
     * Чи вважати збій таким, що триває: його кінець не раніше ніж за 40 хв до найсвіжіших даних.
     *
     * @param end        кінець збою
     * @param latestData момент найсвіжіших даних (null — зараз)
     * @return true, якщо триває
     */
    public boolean isOngoing(Instant end, Instant latestData) {
        Instant ref = latestData == null ? now() : latestData;
        return !end.isBefore(ref.minus(Duration.ofMinutes(40)));
    }
}
