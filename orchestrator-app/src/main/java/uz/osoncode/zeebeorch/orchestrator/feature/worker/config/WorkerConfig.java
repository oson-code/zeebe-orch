package uz.osoncode.zeebeorch.orchestrator.feature.worker.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import uz.osoncode.zeebeorch.routing.lifecycle.LifecyclePolicy;

@Configuration
@EnableConfigurationProperties(WorkerProperties.class)
public class WorkerConfig {

    @Bean
    LifecyclePolicy lifecyclePolicy(WorkerProperties properties) {
        return new LifecyclePolicy(properties.degradedAfter(), properties.lostAfter(), properties.lostDrain());
    }
}
