package uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums;

import lombok.RequiredArgsConstructor;

/** Camunda's two REST APIs. */
@RequiredArgsConstructor
public enum CamundaApiRoot {
    /** Processes, tasks, identity and so on. A physical tenant has its own. */
    ENGINE("/v2"),
    /** The whole cluster: status, topology, backups, exporting, rebalancing and restore. */
    CLUSTER("/cluster/v2");

    private final String path;

    public String path() {
        return path;
    }
}
