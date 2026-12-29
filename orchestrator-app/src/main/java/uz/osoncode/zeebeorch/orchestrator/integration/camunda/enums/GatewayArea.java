package uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums;

/** Sensitive parts of Camunda's API. */
public enum GatewayArea {
    /** Reading Camunda's own secrets. */
    SECRETS,
    /** Changing the engine's clock. Only for tests. */
    CLOCK,
    /** Cluster administration and recovery. */
    RECOVERY,
    /** Changing users, groups, roles, tenants and authorizations. */
    IDENTITY
}
