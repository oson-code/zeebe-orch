package uz.osoncode.zeebeorch.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;

import io.camunda.client.CamundaClient;
import io.camunda.zeebe.gateway.protocol.GatewayGrpc;
import io.grpc.MethodDescriptor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.orchestrator.support.CoverageList;

/** Fails when a new Camunda version offers something that docs/zeebe-coverage.md does not mention. */
class ZeebeCoverageTest {

    @Test
    void shouldListEveryMethodOfTheCamundaClient() {
        Set<String> methods = Arrays.stream(CamundaClient.class.getMethods()).filter(method -> !Modifier.isStatic(method.getModifiers())).map(Method::getName).collect(Collectors.toCollection(TreeSet::new));

        assertThat(CoverageList.read("Camunda client").stream().map(CoverageList.Row::name)).containsExactlyInAnyOrderElementsOf(methods);
    }

    @Test
    void shouldListEveryCallOfZeebesGrpcApi() {
        List<String> calls = GatewayGrpc.getServiceDescriptor().getMethods().stream().map(MethodDescriptor::getBareMethodName).toList();

        assertThat(CoverageList.read("Zeebe gRPC").stream().map(CoverageList.Row::name)).containsExactlyInAnyOrderElementsOf(calls);
    }
}
