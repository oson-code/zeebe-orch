package uz.osoncode.zeebeorch.orchestrator.feature.access.api;

import java.text.MessageFormat;
import java.util.List;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;

/**
 * Who is calling, with the permissions held at this moment.
 *
 * @param type   the kind of principal.
 * @param id     its id.
 * @param name   shown in the audit log.
 * @param grants its permissions.
 */
public record Caller(PrincipalType type, String id, String name, List<Grant> grants) {

    /** The orchestrator itself, for changes it makes on its own. */
    public static final Caller SYSTEM = new Caller(PrincipalType.TOKEN, "system", "system", List.of(new Grant(Role.ADMIN, null, null, null)));

    /** @return a text that identifies the principal across all kinds. */
    public String principal() {
        return MessageFormat.format("{0}:{1}", type, id);
    }

    /** @return whether the caller holds the role for this job type. Null asks for a permission without that limit. */
    public boolean may(Role role, String environment, String tenantId, String jobType) {
        return grants.stream().anyMatch(grant -> grant.covers(role, environment, tenantId, jobType));
    }

    /** @return whether the caller holds the role anywhere. */
    public boolean mayAnywhere(Role role) {
        return grants.stream().anyMatch(grant -> grant.role().includes(role));
    }

    /** @throws OrchestratorException when the caller does not hold the role for this job type. */
    public void require(Role role, String environment, String tenantId, String jobType) {
        if (!may(role, environment, tenantId, jobType)) {
            throw new OrchestratorException(ErrorCode.DENY_GRANT, MessageFormat.format("this needs the role {0} for environment {1}, tenant {2}, job type {3}",
                    role, any(environment), any(tenantId), any(jobType)));
        }
    }

    /** @throws OrchestratorException when the caller does not hold the role without limits. */
    public void requireEverywhere(Role role) {
        require(role, null, null, null);
    }

    /** @throws OrchestratorException when the caller does not hold the role anywhere. Results must then be filtered. */
    public void requireAnywhere(Role role) {
        if (!mayAnywhere(role)) {
            throw new OrchestratorException(ErrorCode.DENY_GRANT, MessageFormat.format("this needs the role {0}", role));
        }
    }

    private static String any(String value) {
        return value == null ? "any" : value;
    }
}
