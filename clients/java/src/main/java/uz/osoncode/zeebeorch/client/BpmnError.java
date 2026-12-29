package uz.osoncode.zeebeorch.client;

import java.util.Map;

/** Ends a job in a BPMN error, which an error event in the process catches. */
public class BpmnError extends RuntimeException {

    private final String code;
    private final transient Map<String, Object> variables;

    /**
     * @param code    the code the error event waits for.
     * @param message shown in Operate.
     */
    public BpmnError(String code, String message) {
        this(code, message, Map.of());
    }

    /**
     * @param code      the code the error event waits for.
     * @param message   shown in Operate.
     * @param variables variables to write to the process.
     */
    public BpmnError(String code, String message, Map<String, Object> variables) {
        super(message);
        this.code = code;
        this.variables = variables;
    }

    /** @return the code the error event waits for. */
    public String code() {
        return code;
    }

    /** @return variables to write to the process. */
    public Map<String, Object> variables() {
        return variables == null ? Map.of() : variables;
    }
}
