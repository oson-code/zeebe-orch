package uz.osoncode.zeebeorch.ledger.model;

import java.util.UUID;
import uz.osoncode.zeebeorch.ledger.enums.OfferResult;

/**
 * What became of an offered job.
 *
 * @param result     the outcome.
 * @param dispatchId the run concerned, or null.
 */
public record Offer(OfferResult result, UUID dispatchId) {
}
