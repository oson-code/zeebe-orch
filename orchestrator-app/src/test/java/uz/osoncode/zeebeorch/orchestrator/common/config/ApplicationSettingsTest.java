package uz.osoncode.zeebeorch.orchestrator.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import uz.osoncode.zeebeorch.orchestrator.feature.access.config.AccessProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config.JobFlowProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.config.GatewayProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.config.SecretProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.system.config.LinkProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.config.WorkerProperties;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.config.BrokerProperties;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.config.CamundaProperties;

/** Checks that {@code application.yaml} fits the settings classes, without starting the application. */
class ApplicationSettingsTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer()).withUserConfiguration(Settings.class);

    @EnableConfigurationProperties({AccessProperties.class, WorkerProperties.class, JobFlowProperties.class, GatewayProperties.class, SecretProperties.class, CamundaProperties.class, BrokerProperties.class, LinkProperties.class})
    static class Settings {
    }

    @Test
    void shouldBind_whenNothingIsOverridden() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CamundaProperties.class).environments().get("default").leases()).isTrue();
            assertThat(context.getBean(CamundaProperties.class).environments().get("default").gatewayAreas()).isEmpty();
            assertThat(context.getBean(WorkerProperties.class).heartbeatInterval()).isEqualTo(Duration.ofSeconds(10));
            assertThat(context.getBean(BrokerProperties.class).defaultTransport()).isEqualTo("redis");
            assertThat(context.getBean(BrokerProperties.class).transports()).as("the others have no address").containsOnlyKeys("redis");
        });
    }

    @Test
    void shouldDoWithoutRedis_whenAnotherBrokerIsTheDefault() {
        runner.withPropertyValues("REDIS_URI=", "KAFKA_URI=kafka:9092", "BROKER_DEFAULT=kafka").run(context -> assertThat(context.getBean(BrokerProperties.class).transports()).containsOnlyKeys("kafka"));
    }

    @Test
    void shouldFail_whenTheDefaultBrokerHasNoAddress() {
        runner.withPropertyValues("BROKER_DEFAULT=kafka").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFail_whenTheMarksAreTheWrongWayRound() {
        runner.withPropertyValues("job-flow.high-mark=10", "job-flow.low-mark=20").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFail_whenTheActiveSecretKeyIsUnknown() {
        runner.withPropertyValues("secrets.active-key=missing").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldHideCredentials_whenSettingsArePrinted() {
        runner.withPropertyValues("secrets.active-key=k", "secrets.keys.k=c2VjcmV0", "services.camunda.environments.default.auth.secret=c2VjcmV0", "services.brokers.transports.redis.uri=redis://:c2VjcmV0@host").run(context -> {
            assertThat(context.getBean(SecretProperties.class).toString()).doesNotContain("c2VjcmV0");
            assertThat(context.getBean(CamundaProperties.class).toString()).doesNotContain("c2VjcmV0");
            assertThat(context.getBean(BrokerProperties.class).toString()).doesNotContain("c2VjcmV0");
        });
    }
}
