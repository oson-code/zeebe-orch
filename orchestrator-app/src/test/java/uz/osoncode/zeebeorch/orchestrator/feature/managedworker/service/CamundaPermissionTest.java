package uz.osoncode.zeebeorch.orchestrator.feature.managedworker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;

class CamundaPermissionTest {

    @ParameterizedTest
    @CsvSource({"GET /process-instances/*,GET,/process-instances/1,true", "GET /process-instances/*,GET,/process-instances/1/variables,false", "GET /process-instances/*,DELETE,/process-instances/1,false",
            "GET /process-instances/*,GET,/process-instances/,false", "POST /messages/publication,POST,/messages/publication,true", "GET /a.b,GET,/aXb,false"})
    void shouldMatchWholePathParts(String permission, String method, String path, boolean allowed) {
        assertThat(CamundaPermission.parse(permission).allows(method, path)).isEqualTo(allowed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "GET", "get /x", "GET x", "TRACE /x", "GET /x y", "GET /x?y=1"})
    void shouldRefuse_whenAPermissionIsMalformed(String permission) {
        assertThatThrownBy(() -> CamundaPermission.parse(permission)).isInstanceOf(OrchestratorException.class);
    }
}
