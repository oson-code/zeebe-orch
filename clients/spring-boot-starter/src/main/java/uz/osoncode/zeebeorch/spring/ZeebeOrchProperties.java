package uz.osoncode.zeebeorch.spring;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How this program reaches zeebe-orch.
 *
 * @param url         the address of the orchestrator.
 * @param token       a worker token issued by the orchestrator.
 * @param environment the Camunda environment, as named in the orchestrator.
 * @param tenantId    the Camunda tenant.
 * @param name        names this program in the list of workers; the application name unless set.
 * @param timeout     how long to wait for one answer of the orchestrator.
 * @param enabled     whether to start the workers. Turn this off in tests.
 * @param brokers     the brokers that deliver jobs, by transport.
 */
@ConfigurationProperties("zeebe-orch")
public record ZeebeOrchProperties(String url, String token, @DefaultValue("default") String environment, @DefaultValue("<default>") String tenantId, String name, @DefaultValue("10s") Duration timeout,
                                  @DefaultValue("true") boolean enabled, @DefaultValue Map<String, Broker> brokers) {

    /**
     * A broker.
     *
     * @param uri     its address, such as {@code redis://localhost:6379}.
     * @param options further settings, named by the transport.
     */
    public record Broker(String uri, @DefaultValue Map<String, String> options) {

        @Override
        public String toString() {
            return "Broker[hidden]";
        }
    }

    @Override
    public String toString() {
        return MessageFormat.format("ZeebeOrchProperties[url={0}, environment={1}, tenantId={2}]", url, environment, tenantId);
    }
}
