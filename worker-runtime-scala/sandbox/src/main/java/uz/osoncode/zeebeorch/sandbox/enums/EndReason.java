package uz.osoncode.zeebeorch.sandbox.enums;

/** Why a guest program ended. */
public enum EndReason {
    /** It used too much processor time. */
    CPU,
    /** It used too much memory. */
    MEMORY,
    /** Anything else, such as a crash. */
    OTHER
}
