package uz.osoncode.zeebeorch.api.enums;

/** The answer to beginning a step. */
public enum EffectStatus {
    /** Do the step now, then report its result. */
    PROCEED,
    /** It was done before. Use the stored result. */
    ALREADY_DONE,
    /** It was started before and its outcome is unknown. The job is held; stop working on it. */
    IN_DOUBT
}
