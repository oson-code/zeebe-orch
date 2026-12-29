package uz.osoncode.zeebeorch.ledger.enums;

/** What is known about the incident of a held job. */
public enum IncidentKnowledge {
    /** Zeebe confirmed it. */
    RAISED,
    /** Zeebe was asked to raise it, but its reply is missing. */
    UNCLEAR,
    /** Zeebe was not asked yet. */
    NOT_RAISED
}
