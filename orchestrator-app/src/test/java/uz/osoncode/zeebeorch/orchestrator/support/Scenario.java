package uz.osoncode.zeebeorch.orchestrator.support;

import io.camunda.client.api.search.enums.ElementInstanceState;
import io.camunda.client.api.search.response.ElementInstance;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.zeebe.support.Bpmn;

/** A process with one job type of its own, so that tests don't disturb each other. */
public final class Scenario {

    private final String name = MessageFormat.format("t{0}", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
    private final Api admin = Orchestrator.admin();

    public Scenario() {
        Orchestrator.CAMUNDA.newDeployResourceCommand().addResourceStringUtf8(Bpmn.serviceTask(name, name, ""), MessageFormat.format("{0}.bpmn", name)).send().join();
    }

    public String jobType() {
        return name;
    }

    public long start(Map<String, Object> variables) {
        return Orchestrator.CAMUNDA.newCreateInstanceCommand().bpmnProcessId(name).latestVersion().variables(variables).send().join().getProcessInstanceKey();
    }

    /** @return the elements of the instance that were completed. */
    public List<String> completedElements(long instance) {
        return Orchestrator.CAMUNDA.newElementInstanceSearchRequest().filter(filter -> filter.processInstanceKey(instance).state(ElementInstanceState.COMPLETED)).send().join().items().stream()
                .map(ElementInstance::getElementId).toList();
    }

    public JsonNode route() {
        for (JsonNode route : admin.get("/v1/routes").body()) {
            if (route.get("jobType").asString().equals(name)) {
                return route;
            }
        }
        throw new AssertionError("no route");
    }

    /** Changes settings of the route and waits until the orchestrator works with them. */
    public void configure(Map<String, Object> changes) {
        JsonNode route = route();
        Map<String, Object> settings = new HashMap<>(JsonMapper.shared().convertValue(route.get("settings"), Map.class));
        settings.putAll(changes);
        Api.Answer answer = admin.put(MessageFormat.format("/v1/routes/{0}", route.get("id").asString()), Map.of("version", route.get("version").asLong(), "settings", settings, "targets", route.get("targets")));
        if (answer.status() != 204) {
            throw new AssertionError(MessageFormat.format("route not changed: {0} {1}", answer.status(), answer.body()));
        }
    }

    public JsonNode runs() {
        return admin.get(MessageFormat.format("/v1/dispatches?jobType={0}", name)).body().get("content");
    }

    /** @return the state of the newest run. */
    public String state() {
        JsonNode runs = runs();
        return runs.isEmpty() ? "NONE" : runs.get(0).get("state").asString();
    }
}
