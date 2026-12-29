package uz.osoncode.zeebeorch.orchestrator.feature.secret.api;

import java.util.Collection;
import java.util.UUID;

/** What other features may do with secrets. */
public interface SecretApi {

    /** @throws OrchestratorException when a secret does not exist or belongs to another tenant. */
    void requireUsable(String tenantId, Collection<UUID> secretIds);

    /** @return the value. Never log it, store it or show it to a person. */
    String reveal(UUID secretId);
}
