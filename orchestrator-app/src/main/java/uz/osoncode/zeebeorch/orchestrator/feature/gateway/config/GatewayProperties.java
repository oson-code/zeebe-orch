package uz.osoncode.zeebeorch.orchestrator.feature.gateway.config;

import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * The Camunda gateway.
 *
 * @param maxBody           the largest request body in bytes, which also limits document uploads.
 * @param keepIdempotencyKeys how long a repeated command gets its first answer.
 */
@Validated
@ConfigurationProperties("camunda-gateway")
public record GatewayProperties(@DefaultValue("20971520") @Positive int maxBody, @DefaultValue("7d") Duration keepIdempotencyKeys) {
}
