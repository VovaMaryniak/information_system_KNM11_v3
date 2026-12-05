package ua.knm.netpulse.collector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import ua.knm.netpulse.collector.dto.CollectedBatch;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.Probe;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.normalizer.ProviderDirectory;
import ua.knm.netpulse.normalizer.RegionDirectory;
import ua.knm.netpulse.repository.ProbeRepository;
import ua.knm.netpulse.support.TestData;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Інтеграційні тести колекторів на збережених фікстурах через WireMock. */
class CollectorsWireMockTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    final ObjectMapper mapper = new ObjectMapper();
    final Instant to = Instant.parse("2026-12-05T15:00:00Z");
    final Instant from = to.minus(Duration.ofDays(1));
    NetPulseProperties props;
    ProviderDirectory providers;
    EntityRegistry registry;

    @BeforeEach
    void setUp() {
        props = new NetPulseProperties();
        NetPulseProperties.ProviderConfig p = new NetPulseProperties.ProviderConfig();
        p.setAsn(15895);
        p.setName("Київстар");
        props.setProviders(List.of(p));
        for (NetPulseProperties.Http h : List.of(props.getIoda(), props.getAtlas(), props.getRipestat())) {
            h.setBaseUrl(wm.baseUrl());
            h.setMinInterval(Duration.ZERO);
            h.setBackoff(Duration.ofMillis(10));
            h.setMaxAttempts(3);
        }
        providers = new ProviderDirectory(props);
        registry = mock(EntityRegistry.class);
    }

    @Test
    void iodaCollectorFetchesSignalsAndEvents() {
        wm.stubFor(get(urlPathEqualTo("/entities/query")).willReturn(okJson(TestData.fixture("ioda/entities-regions-UA.json"))));
        wm.stubFor(get(urlPathEqualTo("/signals/raw/country/UA")).willReturn(okJson(TestData.fixture("ioda/signals-raw-country-UA.json"))));
        wm.stubFor(get(urlPathEqualTo("/signals/raw/asn/15895")).willReturn(okJson(TestData.fixture("ioda/signals-raw-asn-15895.json"))));
        wm.stubFor(get(urlPathMatching("/signals/raw/region/.*")).willReturn(okJson(TestData.fixture("ioda/signals-raw-region-4366.json"))));
        wm.stubFor(get(urlPathEqualTo("/outages/events")).willReturn(okJson(TestData.fixture("ioda/outages-events-country-UA.json"))));
        wm.stubFor(get(urlPathEqualTo("/outages/alerts")).willReturn(okJson(TestData.fixture("ioda/outages-alerts-country-UA.json"))));

        IodaCollector c = new IodaCollector(props, mapper, new RegionDirectory(mapper), providers, registry);
        CollectedBatch b = c.collect(from, to, false);

        assertThat(c.name()).isEqualTo("ioda");
        assertThat(b.observations()).isNotEmpty();
        assertThat(b.observations()).extracting(o -> o.entityKey()).contains("UA", "AS15895", "UA-30", "UA-46");
        assertThat(b.events()).isNotEmpty();
        assertThat(b.warnings()).isEmpty();
        assertThat(b.requests()).isGreaterThan(29);
        verify(registry).setIodaCode("UA-30", "4377");
    }

    @Test
    void iodaCollectorContinuesWhenOneEntityFails() {
        wm.stubFor(get(urlPathEqualTo("/signals/raw/country/UA")).willReturn(okJson(TestData.fixture("ioda/signals-raw-country-UA.json"))));
        wm.stubFor(get(urlPathEqualTo("/signals/raw/asn/15895")).willReturn(aResponse().withStatus(404)));
        wm.stubFor(get(urlPathEqualTo("/outages/events")).willReturn(okJson("{\"data\":[]}")));
        wm.stubFor(get(urlPathEqualTo("/outages/alerts")).willReturn(okJson("{\"data\":[]}")));
        props.getIoda().setRegions(false);
        CollectedBatch b = new IodaCollector(props, mapper, new RegionDirectory(mapper), providers, registry).collect(from, to, false);
        assertThat(b.observations()).isNotEmpty();
        assertThat(b.warnings()).anyMatch(w -> w.contains("asn/15895"));
    }

    @Test
    void retriesOnServerErrorThenSucceeds() {
        wm.stubFor(get(urlPathEqualTo("/signals/raw/country/UA")).inScenario("retry").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503)).willSetStateTo("ok"));
        wm.stubFor(get(urlPathEqualTo("/signals/raw/country/UA")).inScenario("retry").whenScenarioStateIs("ok")
                .willReturn(okJson(TestData.fixture("ioda/signals-raw-country-UA.json"))));
        ApiHttpClient http = new ApiHttpClient("test", props.getIoda(), mapper);
        assertThat(http.getJson("/signals/raw/country/UA?from=1&until=2").path("data").size()).isEqualTo(1);
        assertThat(http.drainRequestCount()).isEqualTo(2);
    }

    @Test
    void retriesOnRateLimit() {
        wm.stubFor(get(urlPathEqualTo("/x")).inScenario("429").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429)).willSetStateTo("ok"));
        wm.stubFor(get(urlPathEqualTo("/x")).inScenario("429").whenScenarioStateIs("ok").willReturn(okJson("{\"ok\":true}")));
        assertThat(new ApiHttpClient("test", props.getIoda(), mapper).getJson("/x").path("ok").asBoolean()).isTrue();
    }

    @Test
    void atlasCollectorReadsProbesAndConnectionLog() {
        String page1 = TestData.fixture("atlas/probes-UA.json").replaceAll("\"next\":\"[^\"]*\"", "\"next\":\"more\"");
        wm.stubFor(get(urlPathEqualTo("/probes/")).withQueryParam("page", com.github.tomakehurst.wiremock.client.WireMock.equalTo("1"))
                .willReturn(okJson(page1)));
        wm.stubFor(get(urlPathEqualTo("/probes/")).withQueryParam("page", com.github.tomakehurst.wiremock.client.WireMock.equalTo("2"))
                .willReturn(okJson(TestData.fixture("atlas/probes-UA-page2.json"))));
        wm.stubFor(get(urlPathEqualTo("/measurements/7000/results/")).willReturn(okJson(TestData.fixture("atlas/msm7000-multi.json"))));
        CollectedBatch b = new AtlasCollector(props, mapper).collect(Instant.parse("2026-11-28T00:00:00Z"), to, true);
        assertThat(b.probes()).hasSize(814);
        assertThat(b.statusChanges()).anyMatch(c -> c.origin().equals("MSM7000"));
        assertThat(b.statusChanges()).anyMatch(c -> c.origin().equals("SNAPSHOT"));
        wm.verify(getRequestedFor(urlPathEqualTo("/measurements/7000/results/")));
    }

    @Test
    void atlasPingCollector() {
        wm.stubFor(get(urlPathEqualTo("/measurements/1001/results/")).willReturn(okJson(TestData.fixture("atlas/msm1001-multi.json"))));
        ProbeRepository repo = mock(ProbeRepository.class);
        Probe p = new Probe(126L);
        p.setLastConnected(to);
        when(repo.findAll()).thenReturn(List.of(p));
        AtlasPingCollector c = new AtlasPingCollector(props, mapper, repo);
        assertThat(c.maxHistoryDays(90)).isEqualTo(3);
        CollectedBatch b = c.collect(to.minus(Duration.ofHours(1)), to, false);
        assertThat(b.observations()).isNotEmpty();
    }

    @Test
    void atlasPingWithoutProbesWarns() {
        ProbeRepository repo = mock(ProbeRepository.class);
        when(repo.findAll()).thenReturn(List.of());
        assertThat(new AtlasPingCollector(props, mapper, repo).collect(from, to, false).warnings()).isNotEmpty();
    }

    @Test
    void ripeStatCollector() {
        wm.stubFor(get(urlPathEqualTo("/country-resource-list/data.json")).willReturn(okJson(TestData.fixture("ripestat/country-resource-list-UA.json"))));
        wm.stubFor(get(urlPathEqualTo("/as-overview/data.json")).willReturn(okJson(TestData.fixture("ripestat/as-overview-AS15895.json"))));
        wm.stubFor(get(urlPathEqualTo("/routing-history/data.json")).willReturn(okJson(TestData.fixture("ripestat/routing-history-AS15895.json"))));
        wm.stubFor(get(urlPathEqualTo("/routing-status/data.json")).willReturn(okJson(TestData.fixture("ripestat/routing-status-AS15895.json"))));
        wm.stubFor(get(urlPathEqualTo("/bgp-update-activity/data.json")).willReturn(okJson(TestData.fixture("ripestat/bgp-update-activity-AS15895-fine.json"))));
        RipeStatCollector c = new RipeStatCollector(props, mapper, providers, registry);
        CollectedBatch b = c.collect(Instant.parse("2026-11-29T00:00:00Z"), Instant.parse("2026-12-05T00:00:00Z"), false);
        assertThat(b.observations()).extracting(o -> o.signal()).contains("ripe.prefixes", "ripe.visibility", "ripe.updates");
        assertThat(c.countryResources()).containsEntry("asn", 2016);
        verify(registry).setHolder(anyInt(), anyString());
        wm.verify(getRequestedFor(urlPathEqualTo("/routing-status/data.json"))
                .withQueryParam("sourceapp", com.github.tomakehurst.wiremock.client.WireMock.equalTo("ua-netpulse")));
    }
}
