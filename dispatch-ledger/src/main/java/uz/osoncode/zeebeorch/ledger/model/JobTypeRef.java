package uz.osoncode.zeebeorch.ledger.model;

/** A job type of one tenant in one environment. */
public record JobTypeRef(String environment, String tenantId, String jobType) {
}
