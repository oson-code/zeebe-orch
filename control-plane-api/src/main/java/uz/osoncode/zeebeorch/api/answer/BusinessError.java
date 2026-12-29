package uz.osoncode.zeebeorch.api.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;

/**
 * The job ended in a BPMN error, caught by an error event in the process.
 *
 * @param errorCode    the code the error event waits for.
 * @param errorMessage shown in Operate.
 * @param variables    variables to write, or null.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BusinessError(@NotBlank String errorCode, String errorMessage, Map<String, Object> variables) {
}
