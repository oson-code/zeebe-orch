package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.entity;

/**
 * How a canary did lately.
 *
 * @param total  finished runs.
 * @param errors runs that ended in a BPMN error.
 * @param fails  runs that failed for technical reasons.
 * @param lost   runs nobody claimed, or whose worker was lost.
 */
public record CanaryRecord(long total, long errors, long fails, long lost) {
}
