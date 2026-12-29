package uz.osoncode.zeebeorch.orchestrator.feature.access.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;

/**
 * Issues a token for a program.
 *
 * @param name      what it is for.
 * @param expiresAt when it stops working, or null.
 * @param grants    what it may do.
 */
public record CreateTokenRequest(@NotBlank @Size(max = 255) String name, @Future Instant expiresAt, @NotEmpty List<@Valid TokenGrant> grants) {

    /** One permission of the token. Null limits mean "all". */
    public record TokenGrant(@NotNull Role role, String environment, String tenantId, String jobTypePattern) {
    }
}
