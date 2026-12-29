package uz.osoncode.zeebeorch.orchestrator.feature.access.api;

import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;

/**
 * One permission.
 *
 * @param role           the role.
 * @param environment    the environment, or null for all.
 * @param tenantId       the tenant, or null for all.
 * @param jobTypePattern the job type, where {@code *} matches any text; null for all.
 */
public record Grant(Role role, String environment, String tenantId, String jobTypePattern) {

    boolean covers(Role wanted, String wantedEnvironment, String wantedTenant, String wantedJobType) {
        return role.includes(wanted)
                && (environment == null || environment.equals(wantedEnvironment))
                && (tenantId == null || tenantId.equals(wantedTenant))
                && (jobTypePattern == null || (wantedJobType != null && matches(wantedJobType)));
    }

    private boolean matches(String jobType) {
        String regex = Arrays.stream(jobTypePattern.split("\\*", -1)).map(Pattern::quote).collect(Collectors.joining(".*"));
        return jobType.matches(regex);
    }
}
