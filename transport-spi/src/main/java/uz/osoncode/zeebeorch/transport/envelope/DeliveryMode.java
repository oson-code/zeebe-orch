package uz.osoncode.zeebeorch.transport.envelope;

/** Whether a message carries real work or only a copy for observation. */
public enum DeliveryMode {
    /** Real work: carries a lease token and must be answered. */
    ACTIVE,
    /** Dark-launch copy: has no lease token, and no answer to it is ever accepted. */
    SHADOW
}
