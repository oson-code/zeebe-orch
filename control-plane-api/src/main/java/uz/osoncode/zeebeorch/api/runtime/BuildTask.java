package uz.osoncode.zeebeorch.api.runtime;

import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;

/**
 * A version to build.
 *
 * @param libraries exact versions of third-party libraries by name.
 */
public record BuildTask(UUID versionId, WorkerLanguage language, String sourceCode, Map<String, String> libraries) {
}
