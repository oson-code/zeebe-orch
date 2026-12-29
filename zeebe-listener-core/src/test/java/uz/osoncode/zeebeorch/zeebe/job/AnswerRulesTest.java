package uz.osoncode.zeebeorch.zeebe.job;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import uz.osoncode.zeebeorch.api.answer.AdHocResult;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.TaskCorrections;
import uz.osoncode.zeebeorch.api.answer.TaskListenerResult;
import uz.osoncode.zeebeorch.transport.envelope.JobKind;

class AnswerRulesTest {

    private static final Completion VARIABLES = Completion.of(Map.of("a", 1));
    private static final Completion AD_HOC = new Completion(null, null, null, new AdHocResult(List.of(), true, false));
    private static final TaskCorrections CORRECTIONS = new TaskCorrections("anna", null, null, null, null, null);

    @ParameterizedTest
    @CsvSource({"BPMN_ELEMENT,true", "EXECUTION_LISTENER,true", "TASK_LISTENER,false", "AD_HOC_SUB_PROCESS,true"})
    void shouldAllowVariables_exceptFromTaskListeners(JobKind kind, boolean allowed) {
        assertThat(AnswerRules.checkCompletion(kind, null, VARIABLES).isEmpty()).isEqualTo(allowed);
    }

    @ParameterizedTest
    @EnumSource(JobKind.class)
    void shouldAllowEachResult_onlyForItsKind(JobKind kind) {
        assertThat(AnswerRules.checkCompletion(kind, null, AD_HOC).isEmpty()).isEqualTo(kind == JobKind.AD_HOC_SUB_PROCESS);
        assertThat(AnswerRules.checkCompletion(kind, "ASSIGNING", task(false, CORRECTIONS)).isEmpty()).isEqualTo(kind == JobKind.TASK_LISTENER);
    }

    @ParameterizedTest
    @CsvSource({"ASSIGNING,true", "UPDATING,true", "COMPLETING,true", "CREATING,false", "CANCELING,false"})
    void shouldAllowDenying_onlyWhereZeebeDoes(String event, boolean allowed) {
        assertThat(AnswerRules.checkCompletion(JobKind.TASK_LISTENER, event, task(true, null)).isEmpty()).isEqualTo(allowed);
    }

    @Test
    void shouldRefuseDenyingAndCorrectingAtOnce() {
        assertThat(AnswerRules.checkCompletion(JobKind.TASK_LISTENER, "ASSIGNING", task(true, CORRECTIONS))).isPresent();
    }

    @ParameterizedTest
    @CsvSource({"BPMN_ELEMENT,true", "AD_HOC_SUB_PROCESS,true", "EXECUTION_LISTENER,false", "TASK_LISTENER,false"})
    void shouldRefuseBpmnErrors_fromListeners(JobKind kind, boolean allowed) {
        assertThat(AnswerRules.checkBpmnError(kind).isEmpty()).isEqualTo(allowed);
    }

    private static Completion task(boolean denied, TaskCorrections corrections) {
        return new Completion(null, null, new TaskListenerResult(denied, null, corrections), null);
    }
}
