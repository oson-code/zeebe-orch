package uz.osoncode.zeebeorch.routing.conflict;

import uz.osoncode.zeebeorch.routing.enums.ConflictCode;

/**
 * The outcome of a check.
 *
 * @param code       the outcome.
 * @param ownerEpoch the ownership number the worker gets when accepted; 0 otherwise.
 * @param detail     an explanation for the caller.
 */
public record ConflictDecision(ConflictCode code, long ownerEpoch, String detail) {

    static ConflictDecision refuse(ConflictCode code, String detail) {
        return new ConflictDecision(code, 0, detail);
    }
}
