package uz.osoncode.zeebeorch.orchestrator.feature.worker.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * When workers count as alive.
 *
 * @param heartbeatInterval how often workers should send a heartbeat.
 * @param degradedAfter     silence after which a worker counts as degraded.
 * @param lostAfter         silence after which a worker is drained as lost.
 * @param lostDrain         how long a lost worker keeps its jobs before it is evicted.
 * @param drainTimeout      how long an ordinary drain may take before it ends by force.
 * @param keepFinished      how long drained and evicted workers stay in lists.
 */
@Validated
@ConfigurationProperties("workers")
public record WorkerProperties(@DefaultValue("10s") Duration heartbeatInterval, @DefaultValue("30s") Duration degradedAfter, @DefaultValue("90s") Duration lostAfter,
                               @DefaultValue("5m") Duration lostDrain, @DefaultValue("5m") Duration drainTimeout, @DefaultValue("7d") Duration keepFinished) {
}
