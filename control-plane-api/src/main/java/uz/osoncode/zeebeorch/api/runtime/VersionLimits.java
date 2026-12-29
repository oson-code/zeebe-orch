package uz.osoncode.zeebeorch.api.runtime;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * What the code of a version may use.
 *
 * @param timeoutSeconds how long one job may run.
 * @param cpuSeconds     processor time for one job.
 * @param heapMb         memory.
 * @param outputKb       log output for one job.
 * @param concurrency    jobs at once per runtime.
 */
public record VersionLimits(@Min(1) @Max(86_400) int timeoutSeconds, @Min(1) @Max(3_600) int cpuSeconds, @Min(16) @Max(2_048) int heapMb, @Min(1) @Max(1_024) int outputKb, @Min(1) @Max(100) int concurrency) {

    /** Enough for calling other systems and reshaping their answers. A version that computes more sets its own limits. */
    public static final VersionLimits DEFAULTS = new VersionLimits(60, 10, 128, 64, 4);
}
