package uz.osoncode.zeebeorch.runtime.exception;

import uz.osoncode.zeebeorch.runtime.enums.KillReason;

/** The code broke a limit and was stopped, so nobody knows how far it got. */
public class SandboxKilledException extends RuntimeException {

    private final KillReason reason;

    public SandboxKilledException(KillReason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public KillReason reason() {
        return reason;
    }
}
