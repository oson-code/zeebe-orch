package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.entity.CanaryRecord;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;

class CanaryGuardTest {

    private static final Guardrail LIMITS = new Guardrail(true, 300, 20, 500, 1_000, 200, 1_000);

    @ParameterizedTest
    @CsvSource({"100,5,10,2,1000", "19,19,19,19,0", "0,0,0,0,0"})
    void shouldKeepTheCanary_whenItIsWithinLimitsOrTooNew(long total, long errors, long fails, long lost, long lag) {
        assertThat(CanaryGuard.judge(new CanaryRecord(total, errors, fails, lost), lag, LIMITS)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"100,6,0,0,0,BPMN errors", "100,0,11,0,0,failures", "100,0,0,3,0,lost", "0,0,0,0,1001,wait"})
    void shouldNameTheProblem_whenALimitIsPassed(long total, long errors, long fails, long lost, long lag, String expected) {
        assertThat(CanaryGuard.judge(new CanaryRecord(total, errors, fails, lost), lag, LIMITS)).hasValueSatisfying(problem -> assertThat(problem).contains(expected));
    }
}
