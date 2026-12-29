package uz.osoncode.zeebeorch.ledger.model;

import java.util.UUID;

/**
 * What a worker presents with every lease call.
 *
 * @param dispatchId   the run.
 * @param leaseToken   the token from the message.
 * @param fencingEpoch the epoch from the message.
 * @param workerId     the calling worker.
 * @param claimId      chosen by the worker for this delivery of the message.
 */
public record LeaseRef(UUID dispatchId, String leaseToken, long fencingEpoch, String workerId, String claimId) {

    /** Leaves out the token. */
    @Override
    public String toString() {
        return java.text.MessageFormat.format("LeaseRef[dispatchId={0}, epoch={1}, workerId={2}]", dispatchId, String.valueOf(fencingEpoch), workerId);
    }
}
