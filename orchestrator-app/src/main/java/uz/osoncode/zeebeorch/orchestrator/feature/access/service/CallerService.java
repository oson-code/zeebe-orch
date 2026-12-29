package uz.osoncode.zeebeorch.orchestrator.feature.access.service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Grant;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.access.config.AccessProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.Identity;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.UserAccount;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.GrantRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.UserRepository;

/** Finds out who is calling and what they may do now. */
@Service
@RequiredArgsConstructor
public class CallerService {

    private final GrantRepository grants;
    private final UserRepository users;
    private final AccessProperties properties;

    /** @throws OrchestratorException when nobody is signed in, or the account was disabled since. */
    public Caller current() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Identity identity)) {
            throw new OrchestratorException(ErrorCode.UNAUTHENTICATED, "sign in first");
        }
        return caller(identity);
    }

    public Caller caller(Identity identity) {
        if (identity.type() == PrincipalType.USER && users.findById(UUID.fromString(identity.id())).filter(UserAccount::enabled).isEmpty()) {
            throw new OrchestratorException(ErrorCode.UNAUTHENTICATED, "the account is disabled");
        }
        return new Caller(identity.type(), identity.id(), identity.name(), grants(identity));
    }

    private List<Grant> grants(Identity identity) {
        List<Grant> stored = grants.findFor(identity.type(), identity.id(), identity.oidcRoles());
        return properties.makesAdmin(identity.oidcRoles()) ? Stream.concat(stored.stream(), Stream.of(new Grant(Role.ADMIN, null, null, null))).toList() : stored;
    }
}
