package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.runtime.VersionLimits;

/**
 * Adds a version. A version never changes afterwards.
 *
 * @param sourceCode         the code.
 * @param libraries          third-party libraries that the code imports, by name with an exact version: npm packages for JavaScript, such as {@code "date-fns": "4.1.0"}, and Maven artifacts for Scala, such as {@code "org.typelevel::cats-core": "2.13.0"}.
 * @param transport          the broker that carries its jobs, such as {@code redis}, or null for the orchestrator's default. The runtimes need its address too.
 * @param limits             what it may use, or null for the defaults.
 * @param egressAllowlist    hosts it may call over HTTP, such as {@code api.example.com}, {@code *.example.com} or {@code api.example.com:8443}.
 * @param camundaPermissions calls it may make through the Camunda gateway, such as {@code POST /messages/publication}. A {@code *} stands for one part of the path.
 * @param secrets            secrets by the name the code uses.
 */
public record CreateVersionRequest(@NotBlank @Size(max = 1_000_000) String sourceCode,
                                   @Size(max = 50) Map<@NotBlank @Size(max = 214) String, @NotBlank @Size(max = 64) String> libraries,
                                   @Size(min = 1, max = 32) String transport, @Valid VersionLimits limits, List<@NotNull @Pattern(regexp = HOST, message = "must be a host like api.example.com or *.example.com:8443") String> egressAllowlist, List<@NotBlank String> camundaPermissions,
                                   Map<@Pattern(regexp = NAME, message = "must be a name like API_KEY") String, @NotNull UUID> secrets) {

    static final String HOST = "(?i)(\\*\\.)?[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:\\d{1,5})?";
    static final String NAME = "[A-Za-z_][A-Za-z0-9_]{0,63}";
}
