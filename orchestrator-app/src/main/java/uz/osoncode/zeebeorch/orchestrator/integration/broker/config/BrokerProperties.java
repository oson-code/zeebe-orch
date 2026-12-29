package uz.osoncode.zeebeorch.orchestrator.integration.broker.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * The brokers.
 *
 * @param defaultTransport the broker for workers that do not ask for one.
 * @param transports       the brokers by transport key, such as {@code redis}. One without an address is left out.
 */
@Validated
@ConfigurationProperties("services.brokers")
public record BrokerProperties(@NotBlank String defaultTransport, @NotEmpty Map<String, Broker> transports) {

    public BrokerProperties {
        transports = transports == null ? Map.of() : transports.entrySet().stream().filter(broker -> StringUtils.hasText(broker.getValue().uri())).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * One broker.
     *
     * @param uri     its address, in its own form.
     * @param options further settings; see the transport.
     */
    public record Broker(String uri, Map<String, String> options) {

        @Override
        public String toString() {
            return "Broker[hidden]";
        }
    }

    @AssertTrue(message = "the default transport must be configured")
    public boolean isDefaultTransportConfigured() {
        return transports.containsKey(defaultTransport);
    }
}
