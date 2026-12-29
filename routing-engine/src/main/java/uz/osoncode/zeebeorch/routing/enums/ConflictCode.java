package uz.osoncode.zeebeorch.routing.enums;

/** The outcome of checking a new worker binding against the existing ones. */
public enum ConflictCode {
    /** Nothing else serves the job type. */
    ACCEPT(200),
    /** Joins the workers already sharing the channel. */
    MERGE_POOL(200),
    /** Runs beside another version, with traffic split by weight. */
    SPLIT_BY_WEIGHT(200),
    /** Something else already serves the job type at the same level. */
    ROUTE_CONFLICT(409),
    /** The worker id belongs to someone else. */
    FENCE_REJECT(409),
    /** The caller has no grant for the tenant or job type. */
    DENY_GRANT(403),
    /** The worker lacks something the job type needs. */
    DENY_CAPABILITY(422);

    private final int httpStatus;

    ConflictCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public boolean accepted() {
        return httpStatus == 200;
    }
}
