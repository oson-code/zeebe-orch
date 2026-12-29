package uz.osoncode.zeebeorch.api.lease;

import uz.osoncode.zeebeorch.api.enums.EffectStatus;

/**
 * Whether to do the step.
 *
 * @param status what to do.
 * @param result the stored result when the step was done before, or null.
 */
public record EffectBeginResponse(EffectStatus status, Object result) {
}
