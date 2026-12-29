package uz.osoncode.zeebeorch.api.lease;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Proves that the caller received the job. Every lease call carries it.
 *
 * @param workerId     the registered worker.
 * @param claimId      a new random value for every message received, repeated in all calls about it. It keeps a
 *                     message that the broker delivers twice from running twice.
 * @param leaseToken   from the job envelope.
 * @param fencingEpoch from the job envelope.
 */
public record Lease(@NotBlank String workerId, @NotBlank @Size(max = 64) String claimId, @NotBlank String leaseToken, @Positive long fencingEpoch) {

    /** Leaves out the token. */
    @Override
    public String toString() {
        return java.text.MessageFormat.format("Lease[workerId={0}, fencingEpoch={1}]", workerId, String.valueOf(fencingEpoch));
    }
}
