package uz.osoncode.zeebeorch.orchestrator.feature.route.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import uz.osoncode.zeebeorch.ledger.enums.RerunPolicy;

/**
 * The settings of a route.
 *
 * @param allowFallback         whether the fallback pool may be used.
 * @param rerunPolicy           what to do when a worker is lost after it started a job. HOLD waits for a person;
 *                              RERUN is only for work that is safe to repeat.
 * @param fetchVariables        process variables to send to workers; empty for all. Leave out personal data that workers don't need.
 * @param requiredCapabilities  what a worker must support.
 * @param leaseTtlSeconds       how long a lease lasts without a heartbeat.
 * @param reconnectGraceSeconds how long a silent worker may take to come back.
 * @param claimTimeoutSeconds   how long a message may wait for a worker.
 * @param zeebeTimeoutSeconds   the job timeout asked of Zeebe; extended while the job runs.
 * @param maxDispatchAttempts   runs in a row that nobody claimed before the job becomes an incident.
 * @param longRunningSeconds    run time after which the job counts as unusually long. Only an alert.
 * @param streamEnabled         whether Zeebe pushes jobs. Faster, but ignores job priority.
 */
public record RouteSettings(
        boolean allowFallback,
        @NotNull RerunPolicy rerunPolicy,
        @NotNull List<String> fetchVariables,
        @NotNull List<String> requiredCapabilities,
        @Min(5) int leaseTtlSeconds,
        @PositiveOrZero int reconnectGraceSeconds,
        @Positive int claimTimeoutSeconds,
        @Min(10) int zeebeTimeoutSeconds,
        @Positive int maxDispatchAttempts,
        @Positive int longRunningSeconds,
        boolean streamEnabled) {

    /**
     * Settings of a route nobody configured yet, for jobs that take seconds to minutes. Longer jobs work too, because heartbeats keep their lease and the orchestrator extends Zeebe's timeout.
     * That timeout is as short as the lease allows: a job that an orchestrator fetched but could not store before it crashed waits exactly that long until Zeebe offers it again.
     */
    public static final RouteSettings DEFAULTS = new RouteSettings(false, RerunPolicy.HOLD, List.of(), List.of(), 60, 300, 300, 120, 10, 3600, false);

    @AssertTrue(message = "zeebeTimeoutSeconds must be at least twice leaseTtlSeconds")
    @JsonIgnore
    public boolean isZeebeTimeoutLongEnough() {
        return zeebeTimeoutSeconds >= 2 * leaseTtlSeconds;
    }
}
