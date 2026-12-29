package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config;

import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import uz.osoncode.zeebeorch.orchestrator.common.util.BackgroundLoop;
import uz.osoncode.zeebeorch.orchestrator.common.util.Signal;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.CanaryGuard;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.FlowMetrics;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.FlowSignals;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.Housekeeping;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.JobIntake;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.LockKeeper;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.OutboxPublisher;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.PollerPlanner;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.Reaper;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service.Settler;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.zeebe.poll.PollerManager;
import uz.osoncode.zeebeorch.zeebe.poll.PollerSettings;

/** The background work. Fetching stops first at shutdown; publishing and settling go on until the end. */
@Configuration
@EnableConfigurationProperties(JobFlowProperties.class)
public class JobFlowConfig {

    private static final int LAST_TO_STOP = 10;
    private static final int FIRST_TO_STOP = 20;

    @Bean(destroyMethod = "close")
    PollerManager pollerManager(CamundaEnvironments environments, JobIntake intake, JobFlowProperties properties) {
        PollerSettings settings = new PollerSettings(properties.highMark(), properties.lowMark(), properties.batch(), Duration.ofMillis(500), Duration.ofSeconds(30));
        return new PollerManager(environments::jobs, intake, settings);
    }

    @Bean
    BackgroundLoop outboxLoop(OutboxPublisher publisher, FlowSignals signals) {
        return new BackgroundLoop("outbox", Duration.ofMillis(500), LAST_TO_STOP, signals.getOutbox(), publisher::publishDue);
    }

    @Bean
    BackgroundLoop settleLoop(Settler settler, FlowSignals signals) {
        return new BackgroundLoop("settler", Duration.ofMillis(500), LAST_TO_STOP, signals.getSettle(), settler::settleDue);
    }

    @Bean
    BackgroundLoop lockLoop(LockKeeper locks, FlowSignals signals) {
        return new BackgroundLoop("lock-keeper", Duration.ofSeconds(2), LAST_TO_STOP, signals.getLocks(), locks::extendDue);
    }

    @Bean
    BackgroundLoop reaperLoop(Reaper reaper) {
        return new BackgroundLoop("reaper", Duration.ofSeconds(1), LAST_TO_STOP, new Signal(), reaper::run);
    }

    @Bean
    BackgroundLoop pollerLoop(PollerPlanner planner) {
        return new BackgroundLoop("poller-planner", Duration.ofSeconds(1), FIRST_TO_STOP, new Signal(), planner::apply);
    }

    @Bean
    BackgroundLoop canaryLoop(CanaryGuard guard) {
        return new BackgroundLoop("canary-guard", Duration.ofSeconds(5), FIRST_TO_STOP, new Signal(), guard::check);
    }

    @Bean
    BackgroundLoop metricsLoop(FlowMetrics metrics) {
        return new BackgroundLoop("metrics", Duration.ofSeconds(10), LAST_TO_STOP, new Signal(), metrics::refresh);
    }

    @Bean
    BackgroundLoop housekeepingLoop(Housekeeping housekeeping) {
        return new BackgroundLoop("housekeeping", Duration.ofMinutes(10), LAST_TO_STOP, new Signal(), housekeeping::clean);
    }
}
