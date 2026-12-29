package uz.osoncode.zeebeorch.orchestrator.feature.access.service;

import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateGrantRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateUserRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.GrantView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.UpdateUserRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.UserView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.mapper.AccessMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.GrantRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.UserRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;

/** Manages the people who sign in with a password, and everyone's permissions. */
@Service
@RequiredArgsConstructor
public class UserService {

    private static final int LONGEST_PASSWORD_BYTES = 72;

    private final UserRepository users;
    private final GrantRepository grants;
    private final PasswordEncoder encoder;
    private final AccessMapper mapper;
    private final AuditApi audit;

    public List<UserView> list(Caller caller) {
        caller.requireEverywhere(Role.ADMIN);
        return users.findAll().stream().map(mapper::toView).toList();
    }

    @Transactional
    public UUID create(Caller caller, CreateUserRequest request) {
        caller.requireEverywhere(Role.ADMIN);
        UUID id = users.insert(request.username(), hash(request.password()), request.displayName());
        audit.record(caller, "USER_CREATED", "USER", id.toString(), Map.of("username", request.username()));
        return id;
    }

    @Transactional
    public void update(Caller caller, UUID id, UpdateUserRequest request) {
        caller.requireEverywhere(Role.ADMIN);
        users.findById(id).orElseThrow(() -> OrchestratorException.notFound("user"));
        if (!request.enabled() && caller.type() == PrincipalType.USER && caller.id().equals(id.toString())) {
            throw OrchestratorException.conflict("you cannot disable your own account");
        }
        users.update(id, request.displayName(), request.enabled());
        if (request.password() != null) {
            users.changePassword(id, hash(request.password()));
        }
        audit.record(caller, "USER_CHANGED", "USER", id.toString(), Map.of("enabled", request.enabled(), "passwordChanged", request.password() != null));
    }

    /** BCrypt reads 72 bytes, and letters outside of ASCII take more than one. */
    private String hash(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > LONGEST_PASSWORD_BYTES) {
            throw OrchestratorException.invalid(MessageFormat.format("the password is longer than {0} bytes", LONGEST_PASSWORD_BYTES));
        }
        return encoder.encode(password);
    }

    public List<GrantView> grants(Caller caller) {
        caller.requireEverywhere(Role.ADMIN);
        return grants.findAll();
    }

    @Transactional
    public UUID grant(Caller caller, CreateGrantRequest request) {
        caller.requireEverywhere(Role.ADMIN);
        UUID id = grants.insert(request.principalType(), request.principalId(), mapper.toGrant(request), caller.name());
        audit.record(caller, "GRANT_CREATED", "GRANT", id.toString(), Map.of("principal", request.principalId(), "role", request.role()));
        return id;
    }

    @Transactional
    public void revokeGrant(Caller caller, UUID id) {
        caller.requireEverywhere(Role.ADMIN);
        if (!grants.anotherAdminExists(id)) {
            throw OrchestratorException.conflict("this is the last administrator");
        }
        if (!grants.delete(id)) {
            throw OrchestratorException.notFound("grant");
        }
        audit.record(caller, "GRANT_DELETED", "GRANT", id.toString(), Map.of());
    }
}
