package uz.osoncode.zeebeorch.orchestrator.integration.camunda.exception;

import lombok.Getter;

/** Camunda gave no answer. */
@Getter
public class CamundaUnavailableException extends RuntimeException {

    private final boolean neverSent;

    /** @param neverSent whether the request certainly did not reach Camunda. */
    public CamundaUnavailableException(String message, boolean neverSent, Throwable cause) {
        super(message, cause);
        this.neverSent = neverSent;
    }
}
