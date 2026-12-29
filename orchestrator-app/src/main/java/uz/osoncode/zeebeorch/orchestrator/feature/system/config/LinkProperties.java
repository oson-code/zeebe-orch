package uz.osoncode.zeebeorch.orchestrator.feature.system.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where people find more.
 *
 * @param traceUrl the address of a trace in Grafana, with {@code {traceId}} in it; or null.
 * @param logsUrl  the address of the logs of a trace, with {@code {traceId}} in it; or null.
 */
@ConfigurationProperties("links")
public record LinkProperties(String traceUrl, String logsUrl) {
}
