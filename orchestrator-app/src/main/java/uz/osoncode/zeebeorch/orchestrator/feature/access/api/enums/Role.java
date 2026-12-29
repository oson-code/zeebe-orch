package uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums;

/** What a principal may do. */
public enum Role {
    /** Everything, on all environments it is granted for. */
    ADMIN,
    /** Drain, evict, route, deploy and decide about held jobs. */
    OPERATOR,
    /** Look. */
    VIEWER,
    /** Register workers and use the lease API. */
    WORKER,
    /** Host managed workers. For the orchestrator's own runtimes. */
    RUNTIME;

    /** @return whether holding this role also gives the other one. */
    public boolean includes(Role other) {
        return this == other || (this == ADMIN && (other == OPERATOR || other == VIEWER)) || (this == OPERATOR && other == VIEWER);
    }
}
