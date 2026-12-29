package uz.osoncode.zeebeorch.client;

import java.text.MessageFormat;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.runtime.RegisterRuntimeRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatRequest;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatResponse;

/** The calls about the worker itself. */
final class WorkerCalls {

    private final Http http;

    WorkerCalls(Http http) {
        this.http = http;
    }

    RegisterResponse register(RegisterRequest request) {
        return http.post("/v1/workers/register", request, RegisterResponse.class);
    }

    RegisterResponse registerVersion(UUID versionId, RegisterRuntimeRequest request) {
        return http.post(MessageFormat.format("/v1/runtime/versions/{0}/workers", versionId), request, RegisterResponse.class);
    }

    WorkerHeartbeatResponse heartbeat(String workerId, long ownerEpoch) {
        return http.post(MessageFormat.format("/v1/workers/{0}/heartbeat", workerId), new WorkerHeartbeatRequest(ownerEpoch), WorkerHeartbeatResponse.class);
    }

    void leave(String workerId) {
        http.call("DELETE", MessageFormat.format("/v1/workers/{0}", workerId), null, Map.of(), WorkerHeartbeatResponse.class);
    }
}
