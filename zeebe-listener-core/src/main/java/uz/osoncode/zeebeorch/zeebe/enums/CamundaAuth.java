package uz.osoncode.zeebeorch.zeebe.enums;

/** How the orchestrator signs in to Camunda. */
public enum CamundaAuth {
    NONE,
    BASIC,
    /** OIDC client credentials. */
    OIDC
}
