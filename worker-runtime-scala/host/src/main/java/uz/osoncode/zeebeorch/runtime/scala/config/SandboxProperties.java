package uz.osoncode.zeebeorch.runtime.scala.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Where user code runs.
 *
 * @param socket           the sandbox.
 * @param startTimeout     how long a program may take to start.
 * @param compileTimeout   how long the compiler may take.
 * @param compilerMemoryMb the memory of the compiler.
 */
@Validated
@ConfigurationProperties("sandbox")
public record SandboxProperties(@NotNull Path socket, @DefaultValue("30s") Duration startTimeout, @DefaultValue("3m") Duration compileTimeout, @Min(256) @DefaultValue("768") int compilerMemoryMb) {
}
