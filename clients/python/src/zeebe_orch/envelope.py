"""The message that every worker receives, whatever the broker."""

import json
from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any, Self

from .enums import DeliveryMode
from .exceptions import EnvelopeFormatError


@dataclass(frozen=True, slots=True)
class LeaseTerms:
    """The time limits of a job."""

    claim_by: datetime
    ttl_seconds: int
    heartbeat_seconds: int

    @classmethod
    def from_json(cls, data: Mapping[str, Any]) -> Self:
        return cls(datetime.fromisoformat(data["claimBy"]), data["ttlSeconds"], data["heartbeatSeconds"])


@dataclass(frozen=True, slots=True)
class JobDetails:
    """What Zeebe says about a job beyond its type."""

    kind: str
    listener_event: str
    process_instance_key: int
    bpmn_process_id: str
    process_definition_key: int
    process_definition_version: int
    element_id: str
    element_instance_key: int
    retries: int
    priority: int
    tags: tuple[str, ...]
    root_process_instance_key: int | None
    business_id: str | None
    physical_tenant_id: str | None
    user_task: Mapping[str, Any] | None
    documents: tuple[Mapping[str, Any], ...]

    @classmethod
    def from_json(cls, data: Mapping[str, Any]) -> Self:
        root = data.get("rootProcessInstanceKey")
        return cls(
            kind=data["kind"],
            listener_event=data.get("listenerEvent") or "",
            process_instance_key=int(data["processInstanceKey"]),
            bpmn_process_id=data["bpmnProcessId"],
            process_definition_key=int(data["processDefinitionKey"]),
            process_definition_version=data["processDefinitionVersion"],
            element_id=data["elementId"],
            element_instance_key=int(data["elementInstanceKey"]),
            retries=data["retries"],
            priority=data["priority"],
            tags=tuple(data.get("tags") or ()),
            root_process_instance_key=None if root is None else int(root),
            business_id=data.get("businessId"),
            physical_tenant_id=data.get("physicalTenantId"),
            user_task=data.get("userTask"),
            documents=tuple(data.get("documents") or ()),
        )


@dataclass(frozen=True, slots=True)
class JobEnvelope:
    """One message. The token and the variables are left out of its text, so that it can be logged."""

    mode: DeliveryMode
    dispatch_id: str
    fencing_epoch: int
    attempt: int
    idempotency_key: str
    environment: str
    tenant_id: str
    job_type: str
    job_key: int
    lease: LeaseTerms
    job: JobDetails
    headers: Mapping[str, str]
    traceparent: str | None
    tracestate: str | None
    lease_token: str | None = field(repr=False)
    variables: Mapping[str, Any] = field(repr=False)

    @classmethod
    def decode(cls, body: bytes) -> Self:
        """
        Reads a message. Fields that this version doesn't know are ignored.

        Raises EnvelopeFormatError when it is not a job.
        """
        try:
            return cls._from_json(json.loads(body))
        except (ValueError, KeyError, TypeError, AttributeError) as e:
            raise EnvelopeFormatError(f"the message is not a job: {type(e).__name__}") from e

    @classmethod
    def _from_json(cls, data: Mapping[str, Any]) -> Self:
        mode = DeliveryMode(data["mode"])
        token = data.get("leaseToken")
        if (mode is DeliveryMode.ACTIVE) != (token is not None):
            raise ValueError("a real job needs a lease token, and a copy must not have one")
        return cls(
            mode=mode,
            dispatch_id=data["dispatchId"],
            fencing_epoch=data["fencingEpoch"],
            attempt=data["attempt"],
            idempotency_key=data["idempotencyKey"],
            environment=data["environment"],
            tenant_id=data["tenantId"],
            job_type=data["jobType"],
            job_key=int(data["jobKey"]),
            lease=LeaseTerms.from_json(data["lease"]),
            job=JobDetails.from_json(data["job"]),
            headers=data.get("headers") or {},
            traceparent=data.get("traceparent"),
            tracestate=data.get("tracestate"),
            lease_token=token,
            variables=data.get("variables") or {},
        )
