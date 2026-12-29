package uz.osoncode.zeebeorch.orchestrator.feature.access.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Grant;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.GrantView;

/** Stores permissions. In the table an asterisk means "all", so that the unique constraint also covers it; here that is null. */
@Repository
@RequiredArgsConstructor
public class GrantRepository {

    private final JdbcClient jdbc;

    /** @return the permissions of a principal, together with those of its roles in the identity provider. */
    public List<Grant> findFor(PrincipalType type, String id, Collection<String> oidcRoles) {
        return jdbc.sql("""
                SELECT role, NULLIF(environment, '*'), NULLIF(tenant_id, '*'), NULLIF(job_type_pattern, '*') FROM access_grant
                WHERE (principal_type = :type AND principal_id = :id) OR (principal_type = 'OIDC_ROLE' AND principal_id = ANY(:roles))""")
                .param("type", type.name()).param("id", id).param("roles", oidcRoles.toArray(String[]::new))
                .query((row, n) -> new Grant(Role.valueOf(row.getString(1)), row.getString(2), row.getString(3), row.getString(4))).list();
    }

    public List<GrantView> findAll() {
        return jdbc.sql("""
                SELECT id, principal_type, principal_id, role, NULLIF(environment, '*'), NULLIF(tenant_id, '*'), NULLIF(job_type_pattern, '*'), created_by, created_at
                FROM access_grant ORDER BY principal_type, principal_id, created_at""")
                .query((row, n) -> new GrantView(row.getObject(1, UUID.class), PrincipalType.valueOf(row.getString(2)), row.getString(3), Role.valueOf(row.getString(4)), row.getString(5),
                        row.getString(6), row.getString(7), row.getString(8), row.getTimestamp(9).toInstant())).list();
    }

    public UUID insert(PrincipalType type, String principalId, Grant grant, String createdBy) {
        return jdbc.sql("""
                INSERT INTO access_grant (principal_type, principal_id, role, environment, tenant_id, job_type_pattern, created_by)
                VALUES (?, ?, ?, COALESCE(?, '*'), COALESCE(?, '*'), COALESCE(?, '*'), ?) RETURNING id""")
                .params(type.name(), principalId, grant.role().name(), grant.environment(), grant.tenantId(), grant.jobTypePattern(), createdBy).query(UUID.class).single();
    }

    public boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM access_grant WHERE id = ?").param(id).update() == 1;
    }

    /** @return whether someone other than through this grant could still administer everything. */
    public boolean anotherAdminExists(UUID withoutGrant) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM access_grant g LEFT JOIN app_user u ON g.principal_type = 'USER' AND g.principal_id = u.id::text
                               WHERE g.role = 'ADMIN' AND g.environment = '*' AND g.tenant_id = '*' AND g.job_type_pattern = '*' AND g.id <> ?
                                 AND (g.principal_type <> 'USER' OR u.enabled))""").param(withoutGrant).query(Boolean.class).single();
    }
}
