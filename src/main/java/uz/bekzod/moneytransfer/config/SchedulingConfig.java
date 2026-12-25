package uz.bekzod.moneytransfer.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty(name = "transfer-retry.enabled", matchIfMissing = true)
public class SchedulingConfig {
}
