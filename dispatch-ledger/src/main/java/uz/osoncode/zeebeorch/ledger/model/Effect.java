package uz.osoncode.zeebeorch.ledger.model;

import uz.osoncode.zeebeorch.ledger.enums.EffectResult;

/**
 * The answer to starting a run-once step.
 *
 * @param result     the outcome.
 * @param storedJson the stored result as JSON when already done, or null.
 */
public record Effect(EffectResult result, String storedJson) {
}
