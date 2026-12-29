package uz.osoncode.zeebeorch.runtime.job;

import tools.jackson.databind.JsonNode;

/** One thing that the code of a worker can ask of the host. */
public interface HostOperation {

    /** @return the name that the code uses. */
    String name();

    /**
     * @param arguments the arguments, from code that is not trusted.
     * @return the result, turned into JSON; null for none.
     * @throws HostCallException when it did not work.
     */
    Object run(JobContext context, JsonNode arguments);
}
