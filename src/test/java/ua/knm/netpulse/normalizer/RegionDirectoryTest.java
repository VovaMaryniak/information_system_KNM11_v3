package ua.knm.netpulse.normalizer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ua.knm.netpulse.support.TestData;

import static org.assertj.core.api.Assertions.assertThat;

class RegionDirectoryTest {

    static RegionDirectory dir;

    @BeforeAll
    static void load() {
        dir = new RegionDirectory(new ObjectMapper());
    }

    @Test
    void loadsAll27Regions() {
        assertThat(dir.regions()).hasSize(27);
        assertThat(dir.get("UA-30")).isPresent();
        assertThat(dir.get("UA-40")).isPresent();
        assertThat(dir.get("UA-43")).isPresent();
    }

    @ParameterizedTest
    @CsvSource({
            "50.4501, 30.5234, UA-30",   // Київ
            "49.8397, 24.0297, UA-46",   // Львів
            "46.4825, 30.7233, UA-51",   // Одеса
            "49.9935, 36.2304, UA-63",   // Харків
            "48.4647, 35.0462, UA-12",   // Дніпро
            "50.3800, 30.1500, UA-32",   // Київська обл. (Ірпінь)
            "44.6166, 33.5254, UA-40",   // Севастополь
            "48.6208, 22.2879, UA-21"    // Ужгород
    })
    void locatesPointsInRegions(double lat, double lon, String iso) {
        assertThat(dir.locate(lat, lon)).contains(iso);
    }

    @Test
    void pointOutsideUkraineIsNotLocated() {
        assertThat(dir.locate(52.2297, 21.0122)).isEmpty(); // Варшава
    }

    @Test
    void snapsCoastalPointToNearestRegion() {
        // точка в морі біля Одеси (~5 км від берега)
        assertThat(dir.locate(46.45, 30.80)).contains("UA-51");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Kiev City|UA-30", "Kiev|UA-32", "L'viv|UA-46", "Odessa|UA-51", "Transcarpathia|UA-21",
            "Khmel'nyts'kyy|UA-68", "Львівська область|UA-46", "Zaporizhzhya|UA-23", "Crimea|UA-43",
            "Sevastopol|UA-40", "Dnipropetrovs'k|UA-12", "Ivano-Frankivs'k|UA-26", "Vinnytsya|UA-05"})
    void resolvesNamesFromDifferentSources(String name, String iso) {
        assertThat(dir.resolveName(name)).contains(iso);
    }

    @Test
    void unknownRegionIsNotResolved() {
        assertThat(dir.resolveName("Unknown Region in Ukraine")).isEmpty();
    }

    @Test
    void allIodaRegionsFromFixtureAreMapped() {
        var root = TestData.json("ioda/entities-regions-UA.json");
        long mapped = 0;
        for (var e : root.path("data")) {
            if (dir.resolveName(e.path("name").asText()).isPresent()) {
                mapped++;
            }
        }
        assertThat(mapped).isEqualTo(27); // 28 записів, «Unknown Region» не відображається
    }

    @Test
    void normalizeNameStripsDecorations() {
        assertThat(RegionDirectory.normalizeName("Ternopil' Oblast")).isEqualTo("ternopil");
        assertThat(RegionDirectory.normalizeName(null)).isEmpty();
    }
}
