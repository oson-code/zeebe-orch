package uz.osoncode.zeebeorch.api.lease;

import java.util.UUID;

/**
 * The answer is stored and will reach Zeebe.
 *
 * @param dispatchId the run.
 * @param repeated   whether the same answer was stored before.
 */
public record AnswerResponse(UUID dispatchId, boolean repeated) {
}
