package uz.osoncode.zeebeorch.ledger.enums;

/** What a worker answered. */
public enum AnswerType {
    COMPLETE(DispatchState.COMPLETED, SettleKind.COMPLETE),
    FAIL(DispatchState.FAILED, SettleKind.FAIL),
    BPMN_ERROR(DispatchState.ERROR_THROWN, SettleKind.THROW_ERROR);

    private final DispatchState finalState;
    private final SettleKind settleKind;

    AnswerType(DispatchState finalState, SettleKind settleKind) {
        this.finalState = finalState;
        this.settleKind = settleKind;
    }

    /** @return the state once Zeebe accepted the answer. */
    public DispatchState finalState() {
        return finalState;
    }

    /** @return the command that delivers the answer. */
    public SettleKind settleKind() {
        return settleKind;
    }
}
