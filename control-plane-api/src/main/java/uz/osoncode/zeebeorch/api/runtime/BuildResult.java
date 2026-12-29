package uz.osoncode.zeebeorch.api.runtime;

import jakarta.validation.constraints.NotBlank;

/**
 * The end of a compilation.
 *
 * @param artifact the archive, or null after a failure.
 * @param log      the compiler's messages.
 */
public record BuildResult(@NotBlank String builderId, byte[] artifact, String log) {
}
