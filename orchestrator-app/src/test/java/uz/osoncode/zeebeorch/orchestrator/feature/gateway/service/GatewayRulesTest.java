package uz.osoncode.zeebeorch.orchestrator.feature.gateway.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.CamundaApiRoot;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.GatewayArea;

class GatewayRulesTest {

    @ParameterizedTest
    @CsvSource({"GET,/topology,VIEWER", "POST,/process-instances/search,VIEWER", "GET,/process-instances/1/statistics/element-instances,VIEWER", "POST,/jobs/search,VIEWER", "POST,/users/search,VIEWER",
            "GET,/variables/1,OPERATOR", "POST,/variables/search,OPERATOR", "GET,/documents/1,OPERATOR", "POST,/process-instances,OPERATOR", "PATCH,/jobs/123,OPERATOR", "POST,/messages/publication,OPERATOR",
            "GET,/groups/a%20b%40c,VIEWER"})
    void shouldAskForARole_whenACallIsAllowed(String method, String path, Role role) {
        GatewayRules.Need need = GatewayRules.check(CamundaApiRoot.ENGINE, method, path);

        assertThat(need.role()).isEqualTo(role);
        assertThat(need.area()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"GET,/secrets/list,SECRETS", "PUT,/clock,CLOCK", "GET,/cluster/v2,RECOVERY", "POST,/users,IDENTITY", "DELETE,/tenants/a,IDENTITY", "GET,/%73ecrets/list,SECRETS"})
    void shouldNameTheArea_whenACallIsSensitive(String method, String path, GatewayArea area) {
        assertThat(GatewayRules.check(CamundaApiRoot.ENGINE, method, path)).isEqualTo(new GatewayRules.Need(Role.ADMIN, area, !"GET".equals(method)));
    }

    @ParameterizedTest
    @CsvSource({"POST,/jobs/activation", "POST,/jobs/1/completion", "POST,/jobs/1/failure", "POST,/jobs/1/error", "POST,/jobs/1/new-in-8.11", "GET,/jobs/1", "POST,/j%6Fbs/activation", "POST,/jobs/activatio%6E",
            "POST,/jobs%2Factivation", "POST,/jobs//activation", "POST,/x/../jobs/activation", "POST,/x/%2e%2e/jobs/activation", "POST,/./jobs/activation", "POST,/jobs/activation/", "POST,/jobs;a=b/activation",
            "POST,/jobs%3Ba/activation", "POST,/j%256Fbs/activation", "POST,/jobs%5Cactivation", "POST,/jobs/%zz", "POST,jobs/activation"})
    void shouldRefuse_whenACallWouldBypassTheLeaseApi(String method, String path) {
        assertThatThrownBy(() -> GatewayRules.check(CamundaApiRoot.ENGINE, method, path)).isInstanceOf(OrchestratorException.class);
    }

    @ParameterizedTest
    @CsvSource({"GET,/status,VIEWER,,false", "GET,/status/upgrade,VIEWER,,false", "GET,/topology,ADMIN,RECOVERY,false", "POST,/status,ADMIN,RECOVERY,true", "POST,/exporting/pause,ADMIN,RECOVERY,true", "GET,/statusx,ADMIN,RECOVERY,false"})
    void shouldOpenOnlyTheStatus_whenTheWholeClusterIsCalled(String method, String path, Role role, GatewayArea area, boolean command) {
        assertThat(GatewayRules.check(CamundaApiRoot.CLUSTER, method, path)).isEqualTo(new GatewayRules.Need(role, area, command));
    }
}
