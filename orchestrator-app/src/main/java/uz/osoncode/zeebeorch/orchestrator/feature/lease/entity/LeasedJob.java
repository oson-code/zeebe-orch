package uz.osoncode.zeebeorch.orchestrator.feature.lease.entity;

import uz.osoncode.zeebeorch.transport.envelope.JobKind;

/** What a lease call needs to know about its run. */
public record LeasedJob(String environment, String tenantId, String jobType, long jobKey, JobKind kind, String listenerEvent, String nativeLeaseToken, String traceparent) {
}
