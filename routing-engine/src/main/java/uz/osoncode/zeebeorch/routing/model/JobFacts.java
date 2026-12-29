package uz.osoncode.zeebeorch.routing.model;

import java.util.Map;

/**
 * What the router knows about a job.
 *
 * @param key                the route key.
 * @param jobKey             the Zeebe job key.
 * @param processInstanceKey the process instance, or 0 when unknown.
 * @param headers            BPMN custom headers.
 */
public record JobFacts(RouteKey key, long jobKey, long processInstanceKey, Map<String, String> headers) {

    public JobFacts {
        headers = Map.copyOf(headers);
    }

    /** @return the key that keeps one process instance on one version. */
    public long stickyKey() {
        return processInstanceKey > 0 ? processInstanceKey : jobKey;
    }
}
