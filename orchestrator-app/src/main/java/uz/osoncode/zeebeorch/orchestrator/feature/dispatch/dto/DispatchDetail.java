package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Everything about one run.
 *
 * @param run      the run.
 * @param runs     all runs of the same job, newest first.
 * @param steps    run-once steps of the job.
 * @param commands commands sent to Zeebe.
 * @param answers  answers, or null when the caller may not see process data.
 */
public record DispatchDetail(DispatchView run, List<DispatchView> runs, List<Step> steps, List<Command> commands, Answers answers) {

    /** A run-once step. */
    public record Step(String name, String state, Instant startedAt, Instant doneAt) {
    }

    /** A command for Zeebe. */
    public record Command(String kind, String state, int attempts, String lastError, Instant createdAt) {
    }

    /**
     * What came back.
     *
     * @param type       the kind of answer, or null.
     * @param payload    the answer, or null.
     * @param lateAnswer an answer that came after the job was held. Evidence for the decision.
     * @param decidedBy  who decided about the held job, or null.
     */
    public record Answers(String type, Map<String, Object> payload, Map<String, Object> lateAnswer, String decidedBy) {
    }
}
