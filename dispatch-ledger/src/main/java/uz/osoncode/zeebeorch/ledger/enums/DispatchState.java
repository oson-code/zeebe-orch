package uz.osoncode.zeebeorch.ledger.enums;

/** The life of one run of a job. */
public enum DispatchState {
    /** Stored, not yet confirmed by the broker. */
    PENDING(true),
    /** Stored by the broker, waiting for a worker. */
    PUBLISHED(true),
    /** A worker is running it. */
    CLAIMED(true),
    /** The worker went silent. It may still come back. */
    SUSPECT(true),
    /** The outcome is unknown. A person decides. */
    HELD(true),
    /** The answer is stored and owed to Zeebe. */
    SETTLING(true),
    /** Zeebe accepted the completion. */
    COMPLETED(false),
    /** Zeebe accepted the failure, or a person chose to fail it. */
    FAILED(false),
    /** Zeebe accepted the BPMN error. */
    ERROR_THROWN(false),
    /** No worker claimed it in time. */
    EXPIRED(false),
    /** The worker was lost, and the job type is marked safe to repeat. */
    LOST(false),
    /** A person approved running the job again. */
    RERUN_APPROVED(false),
    /** The job no longer exists in Zeebe, usually because its process was cancelled. */
    CANCELLED(false),
    /** Given up after too many attempts. */
    QUARANTINED(false);

    private final boolean live;

    DispatchState(boolean live) {
        this.live = live;
    }

    /** @return whether the run is unfinished. The database allows one live run per job. */
    public boolean live() {
        return live;
    }
}
