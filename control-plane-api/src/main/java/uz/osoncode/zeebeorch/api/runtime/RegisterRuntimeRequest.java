package uz.osoncode.zeebeorch.api.runtime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;

/** Registers a running version. */
public record RegisterRuntimeRequest(@NotBlank @Size(max = 128) String workerId, Map<String, String> metadata) {
}
