package uz.osoncode.zeebeorch.orchestrator.feature.gateway.entity;

/** Whose command it is. Keys of different callers never meet. */
public record CommandKey(String environment, String principal, String key) {
}
