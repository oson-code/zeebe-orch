package uz.osoncode.zeebeorch.orchestrator.feature.access.service;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Grant;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.access.config.AccessProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.GrantRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.UserRepository;

/** Creates the first administrator, so a new installation can be signed in to. There is no built-in password. */
@Slf4j
@Component
@RequiredArgsConstructor
public class FirstAdminCreator implements ApplicationRunner {

    private final AccessProperties properties;
    private final UserRepository users;
    private final GrantRepository grants;
    private final PasswordEncoder encoder;
    private final TransactionTemplate transactions;

    @Override
    public void run(ApplicationArguments arguments) {
        AccessProperties.FirstAdmin admin = properties.firstAdmin();
        if (admin == null || admin.password() == null || admin.password().isBlank()) {
            return;
        }
        transactions.executeWithoutResult(tx -> createOnce(admin));
    }

    private void createOnce(AccessProperties.FirstAdmin admin) {
        if (users.isEmpty()) {
            UUID id = users.insert(admin.username(), encoder.encode(admin.password()), admin.username());
            grants.insert(PrincipalType.USER, id.toString(), new Grant(Role.ADMIN, null, null, null), "system");
            log.info("created the first administrator: username={}", admin.username());
        }
    }
}
