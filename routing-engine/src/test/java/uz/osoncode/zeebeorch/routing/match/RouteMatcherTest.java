package uz.osoncode.zeebeorch.routing.match;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.routing.enums.DecisionReason;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;
import uz.osoncode.zeebeorch.routing.model.JobFacts;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.routing.model.RouteOverride;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;
import uz.osoncode.zeebeorch.routing.model.RoutingDecision;
import uz.osoncode.zeebeorch.routing.model.RoutingSnapshot;

class RouteMatcherTest {

    private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");
    private static final RouteKey KEY = new RouteKey("local", "<default>", "charge-card");
    private static final UUID MAIN = new UUID(0, 1);
    private static final UUID EU = new UUID(0, 2);
    private static final UUID BACKUP = new UUID(0, 3);
    private static final UUID DARK = new UUID(0, 4);

    private final Route general = route(Map.of(), true, primary(MAIN), new RouteTarget(BACKUP, TargetRole.FALLBACK, 0), new RouteTarget(DARK, TargetRole.SHADOW, 0));
    private final Route eu = route(Map.of("region", "eu"), false, primary(EU));

    @Test
    void shouldPreferTheMostSpecificHeaderMatch() {
        assertThat(decide(job(Map.of("region", "eu", "x", "1")), null).poolId()).isEqualTo(EU);
        assertThat(decide(job(Map.of("region", "us")), null).poolId()).isEqualTo(MAIN);
    }

    @Test
    void shouldLetALiveOverrideWin_overAHeaderMatch() {
        RoutingDecision decision = decide(job(Map.of("region", "eu")), null, pin(MAIN, null, false, NOW.plusSeconds(1)));

        assertThat(decision.poolId()).isEqualTo(MAIN);
        assertThat(decision.reason()).isEqualTo(DecisionReason.OVERRIDE);
    }

    @Test
    void shouldIgnoreAnOverride_whenItExpiredOrPinsAnotherInstance() {
        assertThat(decide(job(Map.of("region", "eu")), null, pin(MAIN, null, false, NOW)).poolId()).isEqualTo(EU);
        assertThat(decide(job(Map.of("region", "eu")), null, pin(MAIN, 999L, false, NOW.plusSeconds(9))).poolId()).isEqualTo(EU);
    }

    @Test
    void shouldPreferAnInstancePin_overAJobTypePin() {
        assertThat(decide(job(Map.of()), null, pin(EU, null, false, NOW.plusSeconds(99)), pin(BACKUP, 77L, false, NOW.plusSeconds(9))).poolId()).isEqualTo(BACKUP);
    }

    @Test
    void shouldRouteNormally_whenThePinnedPoolIsDown_unlessThePinIsStrict() {
        assertThat(decide(job(Map.of()), EU, pin(EU, null, false, NOW.plusSeconds(9))).poolId()).isEqualTo(MAIN);
        assertThat(decide(job(Map.of()), EU, pin(EU, null, true, NOW.plusSeconds(9))).reason()).isEqualTo(DecisionReason.NO_TARGET);
    }

    @Test
    void shouldUseTheFallback_onlyWhenTheRouteAllowsIt() {
        RoutingDecision allowed = decide(job(Map.of()), MAIN);

        assertThat(allowed.poolId()).isEqualTo(BACKUP);
        assertThat(allowed.reason()).isEqualTo(DecisionReason.FALLBACK);
        assertThat(decide(job(Map.of("region", "eu")), EU)).isEqualTo(RoutingDecision.none(eu, DecisionReason.NO_TARGET));
    }

    @Test
    void shouldNameShadowsWithoutEverRoutingToThem() {
        assertThat(decide(job(Map.of()), null).shadows()).containsExactly(DARK);
        assertThat(decide(job(Map.of()), null).poolId()).isNotEqualTo(DARK);
    }

    @Test
    void shouldReportNoRoute_forAnUnknownJobType() {
        JobFacts other = new JobFacts(new RouteKey("local", "<default>", "other"), 1, 1, Map.of());

        assertThat(decide(other, null).reason()).isEqualTo(DecisionReason.NO_ROUTE);
    }

    @Test
    void shouldFindATie_whenOneJobCouldMatchBothRoutes() {
        Route gold = route(Map.of("tier", "gold"), false, primary(MAIN));
        Route us = route(Map.of("region", "us"), false, primary(MAIN));

        assertThat(RouteAmbiguity.findTie(gold, List.of(general, eu))).contains(eu);
        assertThat(RouteAmbiguity.findTie(us, List.of(general, eu))).isEmpty();
        assertThat(RouteAmbiguity.findTie(eu, List.of(eu))).isEmpty();
    }

    @Test
    void shouldRefuseWeights_thatDoNotTotalTenThousand() {
        assertThatThrownBy(() -> route(Map.of(), false, new RouteTarget(MAIN, TargetRole.PRIMARY, 9999))).isInstanceOf(InvalidRouteException.class).hasMessageContaining("9999");
        assertThatThrownBy(() -> new RouteTarget(MAIN, TargetRole.SHADOW, 1)).isInstanceOf(InvalidRouteException.class);
        assertThatThrownBy(() -> new RouteTarget(MAIN, TargetRole.CANARY, 10_001)).isInstanceOf(InvalidRouteException.class);
    }

    @Test
    void shouldGiveEqualMatchersOneKey_andNeverMixUpSeparators() {
        assertThat(Route.matcherKey(Map.of("b", "2", "a", "1"))).isEqualTo("a=1&b=2");
        assertThat(Route.matcherKey(Map.of("a", "1&b=2"))).isNotEqualTo(Route.matcherKey(Map.of("a", "1", "b", "2")));
    }

    private RoutingDecision decide(JobFacts job, UUID down, RouteOverride... pins) {
        return RouteMatcher.decide(new RoutingSnapshot(List.of(general, eu), List.of(pins)), job, pool -> !pool.equals(down), NOW);
    }

    private static JobFacts job(Map<String, String> headers) {
        return new JobFacts(KEY, 5, 77, headers);
    }

    private static RouteOverride pin(UUID pool, Long instance, boolean strict, Instant expiresAt) {
        return new RouteOverride(UUID.randomUUID(), KEY, instance, pool, strict, expiresAt);
    }

    private static RouteTarget primary(UUID pool) {
        return new RouteTarget(pool, TargetRole.PRIMARY, 10_000);
    }

    private static Route route(Map<String, String> matchers, boolean fallback, RouteTarget... targets) {
        return new Route(UUID.randomUUID(), KEY, matchers, fallback, List.of(targets), 1);
    }
}
