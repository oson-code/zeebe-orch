package uz.osoncode.zeebeorch.orchestrator.feature.audit.dto;

import java.time.Instant;
import java.util.Map;

/** An entry of the audit log. */
public record AuditView(long id, Instant occurredAt, String actor, String action, String subjectType, String subjectId, Map<String, Object> detail) {
}
