package uz.osoncode.zeebeorch.orchestrator.feature.audit.service;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.orchestrator.common.util.Json;
import uz.osoncode.zeebeorch.orchestrator.common.web.PageResponse;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.dto.AuditView;

@Service
@RequiredArgsConstructor
public class AuditService implements AuditApi {

    private final JdbcClient jdbc;
    private final Json json;

    @Override
    public void record(Caller actor, String action, String subjectType, String subjectId, Map<String, Object> detail) {
        jdbc.sql("INSERT INTO audit_event (actor, action, subject_type, subject_id, detail) VALUES (?, ?, ?, ?, ?::jsonb)")
                .params(actor.name(), action, subjectType, subjectId, json.write(detail)).update();
    }

    public PageResponse<AuditView> find(Caller caller, String subjectType, String subjectId, int page, int size) {
        caller.requireEverywhere(Role.VIEWER);
        String filter = "FROM audit_event WHERE (CAST(:type AS text) IS NULL OR subject_type = :type) AND (CAST(:id AS text) IS NULL OR subject_id = :id)";
        List<AuditView> rows = jdbc.sql(MessageFormat.format("SELECT id, occurred_at, actor, action, subject_type, subject_id, detail {0} ORDER BY id DESC LIMIT :size OFFSET :offset", filter))
                .param("type", subjectType).param("id", subjectId).param("size", size).param("offset", (long) page * size)
                .query((row, n) -> new AuditView(row.getLong(1), row.getTimestamp(2).toInstant(), row.getString(3), row.getString(4), row.getString(5), row.getString(6), json.map(row.getString(7)))).list();
        long total = jdbc.sql(MessageFormat.format("SELECT count(*) {0}", filter)).param("type", subjectType).param("id", subjectId).query(Long.class).single();
        return new PageResponse<>(rows, total);
    }
}
