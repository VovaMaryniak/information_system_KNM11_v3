package ua.knm.netpulse.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Вмикає планувальник збору ({@code netpulse.scheduler.enabled=true}) та асинхронне виконання.
 */
@Configuration
@EnableAsync
@EnableScheduling
@ConditionalOnProperty(prefix = "netpulse.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
