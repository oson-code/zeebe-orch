package uz.osoncode.zeebeorch.orchestrator.feature.secret.service;

import java.text.MessageFormat;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.api.SecretApi;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.dto.SaveSecretRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.dto.SecretView;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.entity.SealedSecret;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.repository.SecretRepository;

@Service
@RequiredArgsConstructor
public class SecretService implements SecretApi {

    private final SecretRepository secrets;
    private final SecretBox box;
    private final AuditApi audit;

    public List<SecretView> list(Caller caller) {
        caller.requireAnywhere(Role.OPERATOR);
        return secrets.findAll().stream().filter(secret -> caller.may(Role.OPERATOR, null, secret.tenantId(), null)).toList();
    }

    @Transactional
    public UUID save(Caller caller, SaveSecretRequest request) {
        caller.require(Role.OPERATOR, null, request.tenantId(), null);
        UUID id = secrets.save(request.tenantId(), request.name(), box.seal(request.tenantId(), request.name(), request.value()), caller.name());
        audit.record(caller, "SECRET_SAVED", "SECRET", id.toString(), Map.of("tenantId", request.tenantId(), "name", request.name()));
        return id;
    }

    @Transactional
    public void delete(Caller caller, UUID id) {
        SealedSecret secret = secrets.findById(id).orElseThrow(() -> OrchestratorException.notFound("secret"));
        caller.require(Role.OPERATOR, null, secret.tenantId(), null);
        if (secrets.isUsed(id)) {
            throw OrchestratorException.conflict("a worker version uses this secret");
        }
        secrets.delete(id);
        audit.record(caller, "SECRET_DELETED", "SECRET", id.toString(), Map.of("tenantId", secret.tenantId(), "name", secret.name()));
    }

    /** Encrypts everything with the active key, so that older keys can be removed from the configuration. */
    @Transactional
    public int reencrypt(Caller caller, String activeKey) {
        caller.requireEverywhere(Role.ADMIN);
        List<SealedSecret> old = secrets.findNotEncryptedWith(activeKey);
        old.forEach(secret -> secrets.save(secret.tenantId(), secret.name(), box.seal(secret.tenantId(), secret.name(), box.open(secret)), caller.name()));
        audit.record(caller, "SECRETS_REENCRYPTED", "SECRET", activeKey, Map.of("count", old.size()));
        return old.size();
    }

    @Override
    public void requireUsable(String tenantId, Collection<UUID> secretIds) {
        secretIds.forEach(id -> secrets.findById(id).filter(secret -> secret.tenantId().equals(tenantId)).orElseThrow(() -> OrchestratorException.notFound(MessageFormat.format("secret {0} of this tenant", id))));
    }

    @Override
    public String reveal(UUID secretId) {
        return box.open(secrets.findById(secretId).orElseThrow(() -> OrchestratorException.notFound("secret")));
    }
}
