package uz.osoncode.zeebeorch.orchestrator.feature.route.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

class WeightsTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();

    @Test
    void shouldTakeTheShareFromTheOthersInProportion_whenAPoolGetsMore() {
        List<RouteTarget> changed = Weights.give(List.of(new RouteTarget(A, TargetRole.PRIMARY, 7_500), new RouteTarget(B, TargetRole.CANARY, 2_500), new RouteTarget(C, TargetRole.CANARY, 0)), C, 1_000);

        assertThat(weights(changed)).containsOnly(Map.entry(A, 6_750), Map.entry(B, 2_250), Map.entry(C, 1_000));
    }

    @Test
    void shouldStillTotalTenThousand_whenSharesDoNotDivideEvenly() {
        List<RouteTarget> changed = Weights.give(List.of(new RouteTarget(A, TargetRole.PRIMARY, 3_333), new RouteTarget(B, TargetRole.CANARY, 3_333), new RouteTarget(C, TargetRole.CANARY, 3_334)), C, 1);

        assertThat(weights(changed).values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(10_000);
    }

    @Test
    void shouldGiveEverythingBackToThePrimary_whenACanaryHadAllTraffic() {
        List<RouteTarget> changed = Weights.give(List.of(new RouteTarget(A, TargetRole.PRIMARY, 0), new RouteTarget(B, TargetRole.CANARY, 10_000)), B, 0);

        assertThat(weights(changed)).containsOnly(Map.entry(A, 10_000), Map.entry(B, 0));
    }

    @Test
    void shouldLeaveFallbacksAlone_whenWeightsMove() {
        RouteTarget fallback = new RouteTarget(C, TargetRole.FALLBACK, 0);

        assertThat(Weights.give(List.of(new RouteTarget(A, TargetRole.PRIMARY, 10_000), new RouteTarget(B, TargetRole.CANARY, 0), fallback), B, 500)).contains(fallback);
    }

    @Test
    void shouldRefuse_whenNobodyCouldTakeTheRest() {
        assertThatThrownBy(() -> Weights.give(List.of(new RouteTarget(A, TargetRole.PRIMARY, 10_000)), A, 0)).isInstanceOf(InvalidRouteException.class);
        assertThatThrownBy(() -> Weights.give(List.of(new RouteTarget(A, TargetRole.PRIMARY, 10_000)), B, 0)).isInstanceOf(InvalidRouteException.class);
    }

    private static Map<UUID, Integer> weights(List<RouteTarget> targets) {
        return targets.stream().collect(Collectors.toMap(RouteTarget::poolId, RouteTarget::weightBp));
    }
}
