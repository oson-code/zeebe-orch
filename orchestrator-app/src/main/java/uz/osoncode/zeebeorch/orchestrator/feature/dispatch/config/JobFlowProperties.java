package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * How jobs flow through.
 *
 * @param highMark        jobs of one type waiting for a worker at which fetching stops.
 * @param lowMark         waiting jobs at which fetching starts again. Low marks keep Zeebe's own priority order.
 * @param batch           the most jobs, messages or commands handled at once.
 * @param maxOutage       a longer pause than this means the orchestrator was down, and workers get their full time again.
 * @param cancelCheck     how often Zeebe is asked whether a running job still exists. A worker learns of a cancelled process after this time at the latest.
 * @param publishTimeout  how long a broker may take to confirm a message.
 * @param keepFinished    how long finished runs are kept.
 * @param keepEffects     how long results of run-once steps are kept.
 */
@Validated
@ConfigurationProperties("job-flow")
public record JobFlowProperties(@DefaultValue("100") @Positive int highMark, @DefaultValue("50") @PositiveOrZero int lowMark, @DefaultValue("50") @Positive int batch,
                                @DefaultValue("15s") Duration maxOutage, @DefaultValue("30s") Duration cancelCheck, @DefaultValue("10s") Duration publishTimeout, @DefaultValue("30d") Duration keepFinished,
                                @DefaultValue("365d") Duration keepEffects) {

    @AssertTrue(message = "the low mark must be below the high mark")
    public boolean isLowMarkBelowHighMark() {
        return lowMark < highMark;
    }
}
