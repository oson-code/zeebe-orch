package uz.osoncode.zeebeorch.transport.envelope;

/** What produced the job in Camunda. The kind decides which answers are allowed. */
public enum JobKind {
    /** A task or event: service, send, script, business rule, message throw or end. */
    BPMN_ELEMENT,
    /** An execution listener on any element. */
    EXECUTION_LISTENER,
    /** A user task listener, on the model or global. */
    TASK_LISTENER,
    /** An ad-hoc sub-process whose next steps a worker chooses. */
    AD_HOC_SUB_PROCESS
}
