package uz.osoncode.zeebeorch.api.runtime;

import java.text.MessageFormat;
import java.util.Map;
import java.util.UUID;

/**
 * What a runtime needs to run a version.
 *
 * @param artifact what the builder made: a JavaScript module or a Scala archive.
 * @param sha256   the checksum of the artifact.
 * @param secrets  secret values by the name the code uses.
 */
public record Program(UUID versionId, byte[] artifact, String sha256, Map<String, String> secrets) {

    @Override
    public String toString() {
        return MessageFormat.format("Program[versionId={0}]", versionId);
    }
}
