package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.enums;

/** How far the compilation of a version is. */
public enum BuildStatus {
    PENDING,
    BUILDING,
    READY,
    FAILED
}
