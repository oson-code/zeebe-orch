package uz.osoncode.zeebeorch.orchestrator.integration.camunda.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(CamundaProperties.class)
public class CamundaConfig {
}
