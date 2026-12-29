package uz.osoncode.zeebeorch.client;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.api.lease.AbandonRequest;
import uz.osoncode.zeebeorch.api.lease.AnswerResponse;
import uz.osoncode.zeebeorch.api.lease.BpmnErrorRequest;
import uz.osoncode.zeebeorch.api.lease.CompleteRequest;
import uz.osoncode.zeebeorch.api.lease.EffectBeginRequest;
import uz.osoncode.zeebeorch.api.lease.EffectBeginResponse;
import uz.osoncode.zeebeorch.api.lease.EffectFinishRequest;
import uz.osoncode.zeebeorch.api.lease.EffectReleaseRequest;
import uz.osoncode.zeebeorch.api.lease.FailRequest;
import uz.osoncode.zeebeorch.api.lease.JobChangeRequest;
import uz.osoncode.zeebeorch.api.lease.Lease;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatRequest;
import uz.osoncode.zeebeorch.api.lease.LeaseHeartbeatResponse;

/** The calls about one job. */
final class LeaseCalls {

    private final Http http;

    LeaseCalls(Http http) {
        this.http = http;
    }

    LeaseHeartbeatResponse heartbeat(UUID dispatchId, Lease lease) {
        return http.post(path(dispatchId, "heartbeat"), new LeaseHeartbeatRequest(lease), LeaseHeartbeatResponse.class);
    }

    void complete(UUID dispatchId, CompleteRequest request) {
        http.post(path(dispatchId, "complete"), request, AnswerResponse.class);
    }

    void fail(UUID dispatchId, FailRequest request) {
        http.post(path(dispatchId, "fail"), request, AnswerResponse.class);
    }

    void bpmnError(UUID dispatchId, BpmnErrorRequest request) {
        http.post(path(dispatchId, "bpmn-error"), request, AnswerResponse.class);
    }

    void abandon(UUID dispatchId, AbandonRequest request) {
        http.post(path(dispatchId, "abandon"), request, Void.class);
    }

    void change(UUID dispatchId, JobChangeRequest request) {
        http.call("PATCH", path(dispatchId, "job"), request, Map.of(), Void.class);
    }

    EffectBeginResponse beginStep(UUID dispatchId, String step, EffectBeginRequest request) {
        return http.post(stepPath(dispatchId, step, "begin"), request, EffectBeginResponse.class);
    }

    void finishStep(UUID dispatchId, String step, EffectFinishRequest request) {
        http.post(stepPath(dispatchId, step, "finish"), request, Void.class);
    }

    void releaseStep(UUID dispatchId, String step, EffectReleaseRequest request) {
        http.post(stepPath(dispatchId, step, "release"), request, Void.class);
    }

    private static String path(UUID dispatchId, String action) {
        return MessageFormat.format("/v1/leases/{0}/{1}", dispatchId, action);
    }

    private static String stepPath(UUID dispatchId, String step, String action) {
        String encoded = URLEncoder.encode(step, StandardCharsets.UTF_8).replace("+", "%20");
        return MessageFormat.format("/v1/leases/{0}/effects/{1}/{2}", dispatchId, encoded, action);
    }
}
