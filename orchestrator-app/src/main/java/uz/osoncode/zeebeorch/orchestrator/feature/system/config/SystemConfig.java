package uz.osoncode.zeebeorch.orchestrator.feature.system.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(LinkProperties.class)
public class SystemConfig {
}
