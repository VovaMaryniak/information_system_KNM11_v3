package ua.knm.netpulse.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.support.ResourceBundleMessageSource;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.Source;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class HumanFormatterTest {

    /** «Зараз» — 6 грудня 2026, 16:00 за Києвом (UTC+2). */
    static final Instant NOW = Instant.parse("2026-12-06T14:00:00Z");
    static final String NBSP = " ";

    static HumanFormatter formatter() {
        ResourceBundleMessageSource ms = new ResourceBundleMessageSource();
        ms.setBasename("messages");
        ms.setDefaultEncoding("UTF-8");
        ms.setFallbackToSystemLocale(false);
        return new HumanFormatter(ms, new NetPulseProperties(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    final HumanFormatter f = formatter();

    @ParameterizedTest
    @CsvSource({
            "1, година", "2, години", "4, години", "5, годин", "11, годин", "12, годин", "14, годин",
            "21, година", "22, години", "25, годин", "101, година", "111, годин", "0, годин"})
    void ukrainianPluralForms(long n, String word) {
        assertThat(f.plural(n, "hour")).isEqualTo(word);
    }

    @Test
    void countsWithWords() {
        assertThat(f.count(1, "sensor")).isEqualTo("1 датчик");
        assertThat(f.count(3, "sensor")).isEqualTo("3 датчики");
        assertThat(f.count(5, "outage")).isEqualTo("5 збоїв");
        assertThat(f.count(2, "day")).isEqualTo("2 доби");
        assertThat(f.count(7, "day")).isEqualTo("7 діб");
    }

    @Test
    void shortDurations() {
        assertThat(f.duration(0)).isEqualTo("менше хвилини");
        assertThat(f.duration(45)).isEqualTo("45 хв");
        assertThat(f.duration(60)).isEqualTo("1 год");
        assertThat(f.duration(85)).isEqualTo("1 год 25 хв");
        assertThat(f.duration(130)).isEqualTo("2 год 10 хв");
        assertThat(f.duration(1440)).isEqualTo("1 доба");
        assertThat(f.duration(2200)).isEqualTo("1 доба 12 год");
        assertThat(f.duration(5 * 1440 + 60)).isEqualTo("5 діб 1 год");
        assertThat(f.duration(Instant.parse("2026-12-06T10:00:00Z"), Instant.parse("2026-12-06T12:25:00Z"))).isEqualTo("2 год 25 хв");
    }

    @Test
    void durationsInWords() {
        assertThat(f.durationWords(60)).isEqualTo("1 година");
        assertThat(f.durationWords(120)).isEqualTo("2 години");
        assertThat(f.durationWords(300)).isEqualTo("5 годин");
        assertThat(f.durationWords(85)).isEqualTo("1 година 25 хвилин");
        assertThat(f.durationWords(62)).isEqualTo("1 година 2 хвилини");
        assertThat(f.durationWords(21)).isEqualTo("21 хвилина");
        assertThat(f.durationWords(3 * 1440 + 180)).isEqualTo("3 доби 3 години");
    }

    @Test
    void kyivTimeWithGenitiveMonth() {
        assertThat(f.dateTime(Instant.parse("2026-12-06T12:35:00Z"))).isEqualTo("6 грудня, 14:35");
        assertThat(f.dateTime(Instant.parse("2026-07-01T09:05:00Z"))).isEqualTo("1 липня, 12:05"); // літній час UTC+3
        assertThat(f.dateTime(Instant.parse("2025-03-08T10:00:00Z"))).isEqualTo("8 березня 2025, 12:00");
        assertThat(f.time(Instant.parse("2026-12-06T12:35:00Z"))).isEqualTo("14:35");
        assertThat(f.dateTime(null)).isEqualTo("—");
    }

    @Test
    void relativeTime() {
        assertThat(f.relative(NOW.minusSeconds(20))).isEqualTo("щойно");
        assertThat(f.relative(NOW.plusSeconds(120))).isEqualTo("щойно");
        assertThat(f.relative(NOW.minusSeconds(12 * 60))).isEqualTo("12 хв тому");
        assertThat(f.relative(NOW.minusSeconds(2 * 3600 + 600))).isEqualTo("2 год тому");
        assertThat(f.relative(Instant.parse("2026-12-06T06:10:00Z"))).isEqualTo("сьогодні, 08:10");
        assertThat(f.relative(Instant.parse("2026-12-05T12:35:00Z"))).isEqualTo("вчора, 14:35");
        assertThat(f.relative(Instant.parse("2026-12-01T12:35:00Z"))).isEqualTo("1 грудня, 14:35");
    }

    @Test
    void ranges() {
        assertThat(f.range(Instant.parse("2026-12-06T12:10:00Z"), Instant.parse("2026-12-06T14:35:00Z")))
                .isEqualTo("6 грудня, 14:10 – 16:35");
        assertThat(f.range(Instant.parse("2026-12-05T20:00:00Z"), Instant.parse("2026-12-06T00:00:00Z")))
                .isEqualTo("5 грудня, 22:00 – 6 грудня, 02:00");
    }

    @Test
    void statusesFromConfiguredThresholds() {
        assertThat(f.status(100.0)).isEqualTo(HealthStatus.OK);
        assertThat(f.status(80.0)).isEqualTo(HealthStatus.OK);
        assertThat(f.status(79.9)).isEqualTo(HealthStatus.DEGRADED);
        assertThat(f.status(50.0)).isEqualTo(HealthStatus.DEGRADED);
        assertThat(f.status(49.0)).isEqualTo(HealthStatus.SERIOUS);
        assertThat(f.status(20.0)).isEqualTo(HealthStatus.SERIOUS);
        assertThat(f.status(19.0)).isEqualTo(HealthStatus.DOWN);
        assertThat(f.status(null)).isEqualTo(HealthStatus.NO_DATA);
        assertThat(f.status(Double.NaN)).isEqualTo(HealthStatus.NO_DATA);
        assertThat(f.label(HealthStatus.SERIOUS)).isEqualTo("Серйозний збій");
        assertThat(f.label(HealthStatus.DOWN)).isEqualTo("Немає зв’язку");
        assertThat(f.statusForDrop(0.65)).isEqualTo(HealthStatus.SERIOUS);
        assertThat(f.statusForDrop(0.1)).isEqualTo(HealthStatus.DEGRADED); // збій — не «Норма»
        assertThat(f.statusForDrop(1.0)).isEqualTo(HealthStatus.DOWN);
    }

    @Test
    void customThresholds() {
        NetPulseProperties p = new NetPulseProperties();
        p.getUi().setStatusOk(95);
        ResourceBundleMessageSource ms = new ResourceBundleMessageSource();
        ms.setBasename("messages");
        ms.setDefaultEncoding("UTF-8");
        HumanFormatter h = new HumanFormatter(ms, p, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(h.status(90.0)).isEqualTo(HealthStatus.DEGRADED);
    }

    @Test
    void confidenceLevels() {
        assertThat(f.confidence(0.85)).isEqualTo(ConfidenceLevel.HIGH);
        assertThat(f.confidence(0.7)).isEqualTo(ConfidenceLevel.HIGH);
        assertThat(f.confidence(0.55)).isEqualTo(ConfidenceLevel.MEDIUM);
        assertThat(f.confidence(0.2)).isEqualTo(ConfidenceLevel.LOW);
        assertThat(f.label(ConfidenceLevel.MEDIUM)).isEqualTo("Середня");
        assertThat(f.confidenceHint(0.634)).startsWith("Впевненість 63" + NBSP + "%.");
    }

    @Test
    void valuesWithUnits() {
        assertThat(f.dropFromNormal(0.42)).isEqualTo("−42" + NBSP + "% від норми");
        assertThat(f.dropFromNormal(0.004)).isEqualTo("у межах норми");
        assertThat(f.ofNormal(0.637)).isEqualTo("64" + NBSP + "% від норми");
        assertThat(f.percent(41.6)).isEqualTo("42" + NBSP + "%");
        assertThat(f.sensorsOffline(12, 30)).isEqualTo("12 з 30 датчиків офлайн");
        assertThat(f.sensorsOffline(1, 21)).isEqualTo("1 з 21 датчика офлайн");
        assertThat(f.availability(99.46)).isEqualTo("99,4" + NBSP + "% часу без збоїв");
    }

    @Test
    void humanNames() {
        assertThat(f.signalName("ioda.bgp")).isEqualTo("Доступність мережі зі світу");
        assertThat(f.signalName("ioda.active")).isEqualTo("Відповідь пристроїв на перевірку");
        assertThat(f.signalName("ioda.telescope")).isEqualTo("Фоновий трафік мережі");
        assertThat(f.signalHint("atlas.online")).contains("датчиків");
        assertThat(f.sourceName(Source.ATLAS)).isEqualTo("Датчики RIPE Atlas");
        assertThat(f.locative("UA", "Україна")).isEqualTo("в Україні");
        assertThat(f.locative("UA-63", "Харківська область")).isEqualTo("у Харківській області");
        assertThat(f.locative("UA-14", "Донецька область")).isEqualTo("у Донецькій області");
        assertThat(f.locative("UA-26", "Івано-Франківська область")).isEqualTo("в Івано-Франківській області");
        assertThat(f.locative("UA-30", "м. Київ")).isEqualTo("у Києві");
        assertThat(f.locative("UA-43", "Автономна Республіка Крим")).isEqualTo("в Автономній Республіці Крим");
        assertThat(f.locative("AS15895", "Київстар")).isEqualTo("у мережі «Київстар»");
        assertThat(f.shortName("UA-63", "Харківська область")).isEqualTo("Харківська");
        assertThat(f.shortName("UA-30", "м. Київ")).isEqualTo("Київ");
        assertThat(f.shortName("AS15895", "Київстар")).isEqualTo("Київстар");
    }

    @Test
    void outageSummarySentence() {
        String s = f.outageSummary("Київстар, Харківська область", Instant.parse("2026-12-06T12:10:00Z"),
                Instant.parse("2026-12-06T14:35:00Z"), 0.65, 3, 0, false);
        assertThat(s).isEqualTo("Київстар, Харківська область: зв’язок упав на 65" + NBSP
                + "% з 14:10 до 16:35 (2 год 25 хв). Підтверджено 3 джерелами.");
        String older = f.outageSummary("Луганська область", Instant.parse("2026-11-09T05:10:00Z"),
                Instant.parse("2026-11-10T17:50:00Z"), 1.0, 1, 2, false);
        assertThat(older).isEqualTo("Луганська область: зв’язок упав на 100" + NBSP
                + "% з 9 листопада, 07:10 до 10 листопада, 19:50 (1 доба 12 год). Помічено одним джерелом. Офлайн 2 датчики.");
        String ongoing = f.outageSummary("Сумська область", Instant.parse("2026-12-06T13:00:00Z"), NOW, 0.4, 2, 0, true);
        assertThat(ongoing).isEqualTo("Сумська область: зв’язок упав на 40" + NBSP
                + "% і досі не відновився (з 15:00, вже 1 год). Підтверджено 2 джерелами.");
    }

    @Test
    void ongoingDetection() {
        assertThat(f.isOngoing(NOW.minusSeconds(600), null)).isTrue();
        assertThat(f.isOngoing(NOW.minusSeconds(3600), null)).isFalse();
        assertThat(f.isOngoing(NOW.minusSeconds(3600), NOW.minusSeconds(3000))).isTrue();
    }

    @Test
    void missingKeyFallsBackToKey() {
        assertThat(f.msg("no.such.key")).isEqualTo("no.such.key");
    }
}
