package uz.osoncode.zeebeorch.orchestrator.feature.secret.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.orchestrator.common.web.Created;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.config.SecretProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.dto.SaveSecretRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.dto.SecretView;
import uz.osoncode.zeebeorch.orchestrator.feature.secret.service.SecretService;

/** Secrets can be written and deleted, never read. */
@RestController
@RequestMapping("/v1/secrets")
@RequiredArgsConstructor
public class SecretController {

    private final SecretService secrets;
    private final SecretProperties properties;

    /** How many secrets were encrypted again. */
    public record Reencrypted(int count) {
    }

    @GetMapping
    public List<SecretView> list(Caller caller) {
        return secrets.list(caller);
    }

    @PutMapping
    public Created save(Caller caller, @Valid @RequestBody SaveSecretRequest request) {
        return new Created(secrets.save(caller, request));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Caller caller, @PathVariable UUID id) {
        secrets.delete(caller, id);
    }

    @PostMapping("/reencrypt")
    public Reencrypted reencrypt(Caller caller) {
        return new Reencrypted(secrets.reencrypt(caller, properties.activeKey()));
    }
}
