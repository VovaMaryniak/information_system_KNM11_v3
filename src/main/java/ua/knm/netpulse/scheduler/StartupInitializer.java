package ua.knm.netpulse.scheduler;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.knm.netpulse.normalizer.EntityRegistry;
import ua.knm.netpulse.repository.FetchLogRepository;

import java.time.Instant;

/**
 * Синхронно створює довідник сутностей під час старту (незалежно від планувальника)
 * і закриває записи журналу, перерваних попередньою зупинкою застосунку.
 */
@Component
public class StartupInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupInitializer.class);

    private final EntityRegistry registry;
    private final FetchLogRepository fetchLog;

    public StartupInitializer(EntityRegistry registry, FetchLogRepository fetchLog) {
        this.registry = registry;
        this.fetchLog = fetchLog;
    }

    @Override
    public void run(ApplicationArguments args) {
        registry.ensureEntities();
        int n = fetchLog.failInterrupted(Instant.now());
        if (n > 0) {
            log.warn("Marked {} interrupted fetch_log entries as FAILED", n);
        }
    }
}
