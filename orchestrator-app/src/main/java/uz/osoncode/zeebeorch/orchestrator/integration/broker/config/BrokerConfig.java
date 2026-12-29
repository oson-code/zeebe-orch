package uz.osoncode.zeebeorch.orchestrator.integration.broker.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(BrokerProperties.class)
public class BrokerConfig {
}
