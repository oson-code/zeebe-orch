package uz.osoncode.zeebeorch.runtime.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.client.ZeebeOrch;
import uz.osoncode.zeebeorch.runtime.egress.EgressClient;
import uz.osoncode.zeebeorch.runtime.egress.EgressSettings;
import uz.osoncode.zeebeorch.runtime.job.GuestAnswers;
import uz.osoncode.zeebeorch.runtime.job.HostOperation;
import uz.osoncode.zeebeorch.runtime.job.VersionRunner;
import uz.osoncode.zeebeorch.runtime.sandbox.SandboxFactory;

/** The parts that all runtimes share. A runtime adds a {@link SandboxFactory}. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(RuntimeProperties.class)
@ComponentScan("uz.osoncode.zeebeorch.runtime")
public class RuntimeConfig {

    private static final int KB = 1024;

    @Bean
    public EgressClient egressClient(RuntimeProperties properties) {
        RuntimeProperties.Egress egress = properties.egress();
        Set<String> opened = egress.openedHosts().stream().map(host -> host.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        return new EgressClient(new EgressSettings(opened, egress.connectTimeout(), egress.timeout(), egress.maxTimeout(), egress.maxAnswerKb() * KB, egress.maxConnections()));
    }

    /** The jobs come and go through the same client library that any Java worker uses. */
    @Bean
    public ZeebeOrch zeebeOrch(RuntimeProperties properties, SandboxFactory factory, OpenTelemetry telemetry) {
        // the client library is made for all programs and therefore takes the global one
        GlobalOpenTelemetry.set(telemetry);
        ZeebeOrch.Builder client = ZeebeOrch.builder().url(properties.url().toString()).token(properties.token()).name(MessageFormat.format("{0}-runtime", factory.language().name().toLowerCase(Locale.ROOT)));
        properties.brokers().forEach((name, broker) -> client.broker(name, broker.uri(), broker.options()));
        return client.build();
    }

    @Bean
    public VersionRunner.RunnerTools runnerTools(List<HostOperation> operations, GuestAnswers answers, JsonMapper json, MeterRegistry metrics) {
        return new VersionRunner.RunnerTools(operations.stream().collect(Collectors.toUnmodifiableMap(HostOperation::name, Function.identity())), answers, json, metrics);
    }
}
