package uz.osoncode.zeebeorch.runtime.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of a runtime.
 *
 * @param url          the orchestrator.
 * @param token        a token with the role RUNTIME.
 * @param pollInterval how often to ask which versions to run.
 * @param brokers      the brokers by name, such as {@code redis}. One without an address is left out.
 * @param egress       limits for calls to the outside.
 */
@Validated
@ConfigurationProperties("runtime")
public record RuntimeProperties(@NotNull URI url, @NotBlank String token, @DefaultValue("3s") Duration pollInterval, @NotEmpty Map<String, Broker> brokers, @Valid @DefaultValue Egress egress) {

    public RuntimeProperties {
        brokers = brokers == null ? Map.of() : brokers.entrySet().stream().filter(broker -> StringUtils.hasText(broker.getValue().uri())).collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * A broker.
     *
     * @param uri     its address.
     * @param options settings of its transport.
     */
    public record Broker(String uri, @DefaultValue Map<String, String> options) {

        @Override
        public String toString() {
            return "Broker[...]";
        }
    }

    /**
     * Calls to the outside that workers make.
     *
     * @param openedHosts hosts inside the own network that workers may call when their version allows it. All others with private addresses are refused.
     */
    public record Egress(@DefaultValue Set<String> openedHosts, @DefaultValue("5s") Duration connectTimeout, @DefaultValue("30s") Duration timeout, @DefaultValue("10m") Duration maxTimeout,
                         @Min(1) @DefaultValue("5120") int maxAnswerKb, @Min(1) @DefaultValue("200") int maxConnections) {
    }

    @Override
    public String toString() {
        return MessageFormat.format("RuntimeProperties[url={0}]", url);
    }
}
