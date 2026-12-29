package uz.osoncode.zeebeorch.orchestrator.feature.secret.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SecretProperties.class)
public class SecretConfig {
}
