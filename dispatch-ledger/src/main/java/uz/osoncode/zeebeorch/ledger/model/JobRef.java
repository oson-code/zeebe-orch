package uz.osoncode.zeebeorch.ledger.model;

/**
 * A Zeebe job. Keys are unique only within one environment.
 *
 * @param environment the Camunda environment.
 * @param jobKey      the job key.
 */
public record JobRef(String environment, long jobKey) {
}
