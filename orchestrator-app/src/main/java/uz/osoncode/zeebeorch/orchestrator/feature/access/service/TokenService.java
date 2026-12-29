package uz.osoncode.zeebeorch.orchestrator.feature.access.service;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.osoncode.zeebeorch.ledger.store.LeaseTokens;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Grant;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateTokenRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreatedToken;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.TokenView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.Identity;
import uz.osoncode.zeebeorch.orchestrator.feature.access.mapper.AccessMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.GrantRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.TokenRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;

/** Issues, checks and revokes tokens for programs. */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenService {

    /** Every token starts with this, which also lets secret scanners find leaked ones. */
    public static final String PREFIX = "zo_";

    private static final int SHOWN_CHARACTERS = 9;
    private static final String RUNTIMES = "runtimes, from the settings";
    private static final String SYSTEM = "system";

    private final TokenRepository tokens;
    private final GrantRepository grants;
    private final AccessMapper mapper;
    private final AuditApi audit;
    private final LeaseTokens random = new LeaseTokens();

    public Optional<Identity> authenticate(String token) {
        Optional<TokenRepository.ActiveToken> found = tokens.findActive(LeaseTokens.hash(token));
        found.ifPresent(active -> tokens.noteUse(active.id()));
        return found.map(active -> new Identity(PrincipalType.TOKEN, active.id().toString(), active.name(), Set.of()));
    }

    public List<TokenView> list(Caller caller) {
        caller.requireEverywhere(Role.ADMIN);
        return tokens.findAll();
    }

    @Transactional
    public CreatedToken create(Caller caller, CreateTokenRequest request) {
        caller.requireEverywhere(Role.ADMIN);
        String token = MessageFormat.format("{0}{1}", PREFIX, random.create());
        UUID id = tokens.insert(request.name(), LeaseTokens.hash(token), token.substring(0, SHOWN_CHARACTERS), request.expiresAt(), caller.name());
        request.grants().forEach(grant -> grants.insert(PrincipalType.TOKEN, id.toString(), mapper.toGrant(grant), caller.name()));
        audit.record(caller, "TOKEN_CREATED", "TOKEN", id.toString(), Map.of("name", request.name()));
        return new CreatedToken(id, token);
    }

    /** Lets the runtimes of this installation in. Several replicas may do this at the same time. */
    @Transactional
    public void acceptRuntimes(String token) {
        tokens.insertOnce(RUNTIMES, LeaseTokens.hash(token), token.substring(0, SHOWN_CHARACTERS), SYSTEM).ifPresent(id -> {
            grants.insert(PrincipalType.TOKEN, id.toString(), new Grant(Role.RUNTIME, null, null, null), SYSTEM);
            tokens.revokeOlder(RUNTIMES, SYSTEM, id);
            log.info("accepted the token of the runtimes from the settings");
        });
    }

    @Transactional
    public void revoke(Caller caller, UUID id) {
        caller.requireEverywhere(Role.ADMIN);
        if (!tokens.revoke(id)) {
            throw OrchestratorException.notFound("active token");
        }
        audit.record(caller, "TOKEN_REVOKED", "TOKEN", id.toString(), Map.of());
    }
}
