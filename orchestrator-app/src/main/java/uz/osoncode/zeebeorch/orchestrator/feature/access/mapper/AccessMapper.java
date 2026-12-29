package uz.osoncode.zeebeorch.orchestrator.feature.access.mapper;

import java.time.Instant;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Grant;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateGrantRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateTokenRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.MeView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.UserView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.UserAccount;

/** Turns access records into what the API shows. */
@Component
public class AccessMapper {

    public UserView toView(UserAccount user) {
        return new UserView(user.id(), user.username(), user.displayName(), user.enabled(), user.lockedUntil() != null && user.lockedUntil().isAfter(Instant.now()));
    }

    public MeView toView(Caller caller) {
        return new MeView(caller.type(), caller.id(), caller.name(), caller.grants());
    }

    public Grant toGrant(CreateGrantRequest request) {
        return new Grant(request.role(), blankToNull(request.environment()), blankToNull(request.tenantId()), blankToNull(request.jobTypePattern()));
    }

    public Grant toGrant(CreateTokenRequest.TokenGrant request) {
        return new Grant(request.role(), blankToNull(request.environment()), blankToNull(request.tenantId()), blankToNull(request.jobTypePattern()));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
