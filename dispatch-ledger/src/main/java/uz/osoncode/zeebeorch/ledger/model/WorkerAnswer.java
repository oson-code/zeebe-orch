package uz.osoncode.zeebeorch.ledger.model;

import java.util.Map;
import uz.osoncode.zeebeorch.ledger.enums.AnswerType;

/**
 * A worker's or operator's answer.
 *
 * @param type    the kind of answer.
 * @param payload what Zeebe needs to know: variables, error code, message, retries, or a listener or ad-hoc result.
 */
public record WorkerAnswer(AnswerType type, Map<String, Object> payload) {

    /** Leaves out the payload, which may hold personal data. */
    @Override
    public String toString() {
        return java.text.MessageFormat.format("WorkerAnswer[type={0}]", type);
    }
}
