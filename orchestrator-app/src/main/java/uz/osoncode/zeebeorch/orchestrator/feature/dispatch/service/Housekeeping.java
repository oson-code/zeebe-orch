package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.config.JobFlowProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.dispatch.repository.DispatchRepository;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.api.GatewayApi;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.api.WorkerApi;

/** Deletes what nobody needs any more. */
@Service
@RequiredArgsConstructor
public class Housekeeping {

    private static final int LIMIT = 1000;

    private final DispatchRepository dispatches;
    private final WorkerApi workers;
    private final GatewayApi gateway;
    private final JobFlowProperties properties;

    /** @return how many runs were deleted, so that a large backlog is worked off without pause. */
    public int clean() {
        dispatches.deleteEffects(properties.keepEffects());
        workers.deleteFinished();
        gateway.deleteExpired();
        return dispatches.deleteFinished(properties.keepFinished(), LIMIT);
    }
}
