package uz.osoncode.zeebeorch.runtime.job;

import java.text.MessageFormat;
import java.util.Map;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.OutcomeUnknownException;

/**
 * Reads the answer of the code: {@code {"type":"complete","completion":{...}}}, {@code {"type":"fail","failure":{...}}},
 * {@code {"type":"error","error":{...}}} or {@code {"type":"unknown","message":...}}.
 */
@Component
public class GuestAnswers {

    private static final String COMPLETE = "complete";

    private final JsonMapper json;
    private final Map<String, Function<JsonNode, Answer>> readers;

    public GuestAnswers(JsonMapper json) {
        this.json = json;
        this.readers = Map.of(
                COMPLETE, answer -> Answer.complete(read(answer.get("completion"), Completion.class)),
                "fail", answer -> Answer.fail(read(answer.get("failure"), Failure.class)),
                "error", answer -> Answer.error(read(answer.get("error"), BusinessError.class)),
                "unknown", GuestAnswers::unknown);
    }

    /**
     * Reads one answer.
     *
     * @param redactor hides secrets in everything that is shown to people. Results are passed on unchanged.
     * @throws OutcomeUnknownException when the code says so, or when its answer makes no sense: it has done its work by then, so the job must not simply run again.
     */
    public Answer read(String answerJson, Redactor redactor) {
        try {
            JsonNode answer = json.readTree(answerJson);
            Function<JsonNode, Answer> reader = readers.get(answer.path("type").asString(""));
            if (reader == null) {
                throw new OutcomeUnknownException("the worker returned something that is not an answer");
            }
            return reader.apply(COMPLETE.equals(answer.path("type").asString("")) ? answer : json.readTree(redactor.clean(answerJson)));
        } catch (JacksonException e) {
            throw new OutcomeUnknownException(redactor.clean(MessageFormat.format("the worker returned an answer in the wrong form: {0}", e.getOriginalMessage())));
        }
    }

    private <T> T read(JsonNode value, Class<T> type) {
        return json.treeToValue(value == null || value.isNull() ? json.createObjectNode() : value, type);
    }

    private static Answer unknown(JsonNode answer) {
        throw new OutcomeUnknownException(answer.path("message").asString("the worker does not know what happened"));
    }
}
