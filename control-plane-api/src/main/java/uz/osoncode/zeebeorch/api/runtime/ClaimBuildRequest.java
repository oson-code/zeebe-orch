package uz.osoncode.zeebeorch.api.runtime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;

/**
 * Asks for something to build.
 *
 * @param builderId names the builder. Only it may hand in the result.
 * @param language  the language it can build.
 */
public record ClaimBuildRequest(@NotBlank @Size(max = 128) String builderId, @NotNull WorkerLanguage language) {
}
