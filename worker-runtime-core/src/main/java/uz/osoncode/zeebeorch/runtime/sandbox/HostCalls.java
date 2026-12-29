package uz.osoncode.zeebeorch.runtime.sandbox;

/** What the code of a worker may ask of the host. This is all it can reach. */
public interface HostCalls {

    /**
     * @param operation     what to do, such as {@code http}.
     * @param argumentsJson its arguments.
     * @return JSON: {@code {"ok":true,"value":...}}, or {@code {"ok":false,"type":...,"message":...,"outcomeUnknown":...}}.
     */
    String call(String operation, String argumentsJson);

    /** Ends a call that is waiting for the outside, because the code is being stopped. Later calls fail at once. */
    void abort();
}
