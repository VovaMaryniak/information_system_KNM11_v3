package ua.knm.netpulse.scheduler;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import ua.knm.netpulse.normalizer.EntityRegistry;

/**
 * Синхронно створює довідник сутностей під час старту (незалежно від планувальника).
 */
@Component
public class StartupInitializer implements ApplicationRunner {

    private final EntityRegistry registry;

    public StartupInitializer(EntityRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void run(ApplicationArguments args) {
        registry.ensureEntities();
    }
}
