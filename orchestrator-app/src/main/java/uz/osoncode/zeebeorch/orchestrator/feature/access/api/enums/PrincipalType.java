package uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums;

/** Kinds of principals. */
public enum PrincipalType {
    /** A person signing in with a password kept here. */
    USER,
    /** A person known by an identity provider. */
    OIDC_SUBJECT,
    /** Everyone with a role in the identity provider. */
    OIDC_ROLE,
    /** A program with a token issued here. */
    TOKEN
}
