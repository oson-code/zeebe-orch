package uz.osoncode.zeebeorch.runtime.enums;

/** Why code was stopped. */
public enum KillReason {
    /** It ran longer than allowed. */
    TIME,
    /** It used more processor time than allowed. */
    CPU,
    /** It used more memory than allowed. */
    MEMORY,
    /** It broke another limit, such as the depth of calls or the size of its output. */
    OTHER
}
