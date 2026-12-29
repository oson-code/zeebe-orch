package uz.osoncode.zeebeorch.spring;

import java.util.List;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.client.ZeebeOrch;

/** Connects to zeebe-orch when {@code zeebe-orch.url} is set. */
@AutoConfiguration
@ConditionalOnProperty("zeebe-orch.url")
@EnableConfigurationProperties(ZeebeOrchProperties.class)
public class ZeebeOrchAutoConfiguration {

    /**
     * @param properties  the settings.
     * @param application the name of the application.
     * @return the client, for programs that also call Camunda or add workers by hand.
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    public ZeebeOrch zeebeOrch(ZeebeOrchProperties properties, @Value("${spring.application.name:java-worker}") String application) {
        ZeebeOrch.Builder builder = ZeebeOrch.builder().url(properties.url()).token(properties.token()).environment(properties.environment()).tenantId(properties.tenantId())
                .name(properties.name() == null ? application : properties.name()).timeout(properties.timeout());
        properties.brokers().forEach((transport, broker) -> builder.broker(transport, broker.uri(), broker.options()));
        return builder.build();
    }

    @Bean
    @ConditionalOnProperty(name = "zeebe-orch.enabled", matchIfMissing = true)
    WorkerStarter zeebeOrchWorkerStarter(ZeebeOrch client, ListableBeanFactory beans, Environment environment, List<MethodSupport> supports) {
        return new WorkerStarter(client, beans, environment, supports);
    }

    /** The last to be asked, because it takes any result. */
    @Bean
    @Order
    MethodSupport zeebeOrchStandardSupport(ObjectProvider<JsonMapper> json) {
        return new StandardSupport(values(json));
    }

    /** With the JSON settings of the application, if it has any. */
    private static Values values(ObjectProvider<JsonMapper> json) {
        return new Values(json.getIfUnique(JsonMapper::shared));
    }

    /** For methods that use the types of Camunda's Java client. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.camunda.client.api.response.ActivatedJob")
    static class CamundaClientTypes {

        @Bean
        CamundaGateway zeebeOrchCamundaGateway(ZeebeOrchProperties properties) {
            return new CamundaGateway(properties);
        }

        @Bean
        @Order(0)
        MethodSupport zeebeOrchCamundaClientSupport(ObjectProvider<JsonMapper> json, CamundaGateway gateway) {
            return new CamundaClientSupport(values(json), gateway);
        }
    }

    /** For methods that use the types of Camunda's Spring Boot starter. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.camunda.client.exception.CamundaError")
    static class CamundaStarterTypes {

        @Bean
        @Order(0)
        MethodSupport zeebeOrchCamundaStarterSupport(ObjectProvider<JsonMapper> json, CamundaGateway gateway) {
            return new CamundaStarterSupport(values(json), gateway);
        }
    }
}
