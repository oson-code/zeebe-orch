package uz.osoncode.zeebeorch.orchestrator.feature.route.api;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * When to take a canary back automatically. Rates are in basis points of the runs in the window.
 *
 * @param enabled           whether to watch.
 * @param windowSeconds     how far back to look.
 * @param minSamples        finished runs needed before judging.
 * @param maxErrorBp        BPMN errors.
 * @param maxFailBp         technical failures.
 * @param maxLeaseTimeoutBp runs whose worker was lost or never claimed them.
 * @param maxBrokerLag      messages waiting for the canary.
 */
public record Guardrail(boolean enabled, @Positive int windowSeconds, @Positive int minSamples, @PositiveOrZero int maxErrorBp, @PositiveOrZero int maxFailBp,
                        @PositiveOrZero int maxLeaseTimeoutBp, @PositiveOrZero long maxBrokerLag) {
}
