package ua.knm.netpulse.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ua.knm.netpulse.collector.RipeStatCollector;
import ua.knm.netpulse.config.NetPulseProperties;
import ua.knm.netpulse.domain.FetchLog;
import ua.knm.netpulse.domain.SignalType;
import ua.knm.netpulse.repository.FetchLogRepository;
import ua.knm.netpulse.repository.OutageEventRepository;
import ua.knm.netpulse.repository.ProbeRepository;
import ua.knm.netpulse.repository.SignalStore;
import ua.knm.netpulse.repository.SourceEventRepository;
import ua.knm.netpulse.scheduler.PipelineService;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Стан системи і журнал запусків збору.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Status", description = "Стан системи, джерел і журнал збору")
public class StatusController {

    private final SignalStore store;
    private final ProbeRepository probes;
    private final SourceEventRepository sourceEvents;
    private final OutageEventRepository outages;
    private final FetchLogRepository fetchLog;
    private final PipelineService pipeline;
    private final RipeStatCollector ripeStat;
    private final NetPulseProperties props;

    public StatusController(SignalStore store, ProbeRepository probes, SourceEventRepository sourceEvents,
                            OutageEventRepository outages, FetchLogRepository fetchLog, PipelineService pipeline,
                            RipeStatCollector ripeStat, NetPulseProperties props) {
        this.store = store;
        this.probes = probes;
        this.sourceEvents = sourceEvents;
        this.outages = outages;
        this.fetchLog = fetchLog;
        this.pipeline = pipeline;
        this.ripeStat = ripeStat;
        this.props = props;
    }

    @GetMapping("/status")
    @Operation(summary = "Стан системи: обсяги даних, останні дані кожного сигналу, стан колекторів")
    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("now", Instant.now());
        out.put("signalPoints", store.count());
        out.put("probes", probes.count());
        out.put("probesOnline", probes.findAll().stream().filter(p -> p.isOnline()).count());
        out.put("sourceEvents", sourceEvents.count());
        out.put("outageEvents", outages.count());
        out.put("defaultDetector", props.getDetection().getDefaultDetector());
        out.put("defaultFusion", props.getDetection().getDefaultFusion());
        Map<String, Object> latest = new LinkedHashMap<>();
        for (SignalType st : SignalType.values()) {
            latest.put(st.key(), store.latestTs(st.key()));
        }
        out.put("latestBySignal", latest);
        Map<String, Object> collectors = new LinkedHashMap<>();
        for (String c : pipeline.collectorNames()) {
            Map<String, Object> m = new LinkedHashMap<>();
            fetchLog.findFirstByCollectorOrderByStartedAtDesc(c).ifPresent(f -> {
                m.put("lastRun", f.getStartedAt());
                m.put("lastStatus", f.getStatus());
                m.put("lastMessage", f.getMessage());
            });
            fetchLog.findFirstByCollectorAndStatusOrderByStartedAtDesc(c, FetchLog.Status.OK.name())
                    .ifPresent(f -> m.put("lastSuccess", f.getFinishedAt()));
            collectors.put(c, m);
        }
        out.put("collectors", collectors);
        out.put("countryResources", ripeStat.countryResources());
        return out;
    }

    @GetMapping("/fetch-log")
    @Operation(summary = "Журнал запусків збору (останні записи)")
    public List<FetchLog> fetchLog(@RequestParam(defaultValue = "100") int limit) {
        return fetchLog.findAllByOrderByStartedAtDesc(PageRequest.of(0, Math.max(1, Math.min(limit, 1000))));
    }
}
