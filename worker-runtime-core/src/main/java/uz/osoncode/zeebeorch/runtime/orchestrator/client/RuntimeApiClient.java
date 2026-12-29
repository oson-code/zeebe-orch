package uz.osoncode.zeebeorch.runtime.orchestrator.client;

import java.text.MessageFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.osoncode.zeebeorch.api.enums.WorkerLanguage;
import uz.osoncode.zeebeorch.api.runtime.Assignment;
import uz.osoncode.zeebeorch.api.runtime.BuildResult;
import uz.osoncode.zeebeorch.api.runtime.BuildTask;
import uz.osoncode.zeebeorch.api.runtime.ClaimBuildRequest;
import uz.osoncode.zeebeorch.api.runtime.Program;
import uz.osoncode.zeebeorch.runtime.exception.OrchestratorUnavailableException;
import uz.osoncode.zeebeorch.runtime.orchestrator.config.OrchestratorClientConfig;

/** Asks the orchestrator what to run and what to compile. */
@Component
public class RuntimeApiClient {

    private final RestClient orchestrator;

    public RuntimeApiClient(@Qualifier(OrchestratorClientConfig.ORCHESTRATOR_CLIENT) RestClient orchestrator) {
        this.orchestrator = orchestrator;
    }

    /** @return the versions to run now. */
    public List<Assignment> assignments(WorkerLanguage language) {
        return call("the assignments", () -> orchestrator.get().uri("/v1/runtime/assignments?language={language}", language).retrieve().body(new ParameterizedTypeReference<>() { }));
    }

    public Program program(UUID versionId) {
        return call("a program", () -> orchestrator.get().uri("/v1/runtime/versions/{id}/program", versionId).retrieve().body(Program.class));
    }

    /** @return something to build, if there is any. */
    public Optional<BuildTask> claimBuild(ClaimBuildRequest request) {
        return Optional.ofNullable(call("a build", () -> orchestrator.post().uri("/v1/runtime/builds/claim").contentType(MediaType.APPLICATION_JSON).body(request).retrieve().body(BuildTask.class)));
    }

    public void finishBuild(UUID versionId, BuildResult result) {
        call("the end of a build", () -> orchestrator.post().uri("/v1/runtime/builds/{id}/result", versionId).contentType(MediaType.APPLICATION_JSON).body(result).retrieve().toBodilessEntity());
    }

    /** @throws OrchestratorUnavailableException when there is no usable answer. */
    private static <T> T call(String what, Supplier<T> request) {
        try {
            return request.get();
        } catch (RestClientException e) {
            throw new OrchestratorUnavailableException(MessageFormat.format("the orchestrator did not take or give {0}: {1}", what, e.getMessage()), e);
        }
    }
}
