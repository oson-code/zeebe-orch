package uz.osoncode.zeebeorch.routing.split;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;

class WeightedSplitterTest {

    private static final int KEYS = 100_000;
    private static final UUID STABLE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID CANARY = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Test
    void shouldAlwaysChooseTheSamePool_forTheSameKey() {
        List<RouteTarget> targets = split(9000, 1000);

        LongStream.range(0, 1000).forEach(key -> assertThat(pool(targets, key, null)).isEqualTo(pool(targets, key, null)));
    }

    @Test
    void shouldFollowTheWeights_overManyKeys() {
        long canary = LongStream.range(0, KEYS).filter(key -> CANARY.equals(pool(split(9000, 1000), zeebeKey(key), null))).count();

        assertThat(canary / (double) KEYS).isCloseTo(0.10, within(0.005));
    }

    @Test
    void shouldKeepEveryCanaryKey_whenTheCanaryGrows() {
        LongStream.range(0, KEYS).map(WeightedSplitterTest::zeebeKey).filter(key -> CANARY.equals(pool(split(9000, 1000), key, null)))
                .forEach(key -> assertThat(pool(split(5000, 5000), key, null)).isEqualTo(CANARY));
    }

    @Test
    void shouldMoveOnlyTheKeysOfADrainingPool_andShareThemByWeight() {
        List<RouteTarget> targets = List.of(new RouteTarget(STABLE, TargetRole.PRIMARY, 6000), new RouteTarget(SECOND, TargetRole.PRIMARY, 2000),
                new RouteTarget(CANARY, TargetRole.CANARY, 2000));
        Map<UUID, Integer> moved = new HashMap<>();

        for (long i = 0; i < KEYS; i++) {
            UUID before = pool(targets, zeebeKey(i), null);
            UUID during = pool(targets, zeebeKey(i), CANARY);
            if (before.equals(CANARY)) {
                moved.merge(during, 1, Integer::sum);
            } else {
                assertThat(during).isEqualTo(before);
            }
        }

        assertThat(moved).containsOnlyKeys(STABLE, SECOND);
        assertThat(moved.get(STABLE) / (double) moved.get(SECOND)).isCloseTo(3.0, within(0.2));
    }

    @Test
    void shouldGiveNothing_toAPoolWithWeightZero() {
        assertThat(LongStream.range(0, KEYS).mapToObj(key -> pool(split(10_000, 0), key, null))).containsOnly(STABLE);
        assertThat(WeightedSplitter.choose(split(10_000, 0), 1, CANARY::equals)).isEmpty();
    }

    @Test
    void shouldChooseNothing_whenNoPoolIsAvailable() {
        assertThat(WeightedSplitter.choose(split(9000, 1000), 1, pool -> false)).isEmpty();
        assertThat(WeightedSplitter.choose(List.of(), 1, pool -> true)).isEmpty();
    }

    /** The bucket function is a public contract; these values must never change. */
    @Test
    void shouldKeepBucketsStable_acrossReleases() {
        assertThat(LongStream.of(1, 2, 2251799813685335L).mapToInt(key -> BucketHasher.bucket(key, 0)).toArray()).containsExactly(6604, 1447, 718);
    }

    /** Zeebe keys count up from a partition prefix. */
    private static long zeebeKey(long counter) {
        return (1L << 51) + counter;
    }

    private static List<RouteTarget> split(int stable, int canary) {
        return List.of(new RouteTarget(STABLE, TargetRole.PRIMARY, stable), new RouteTarget(CANARY, TargetRole.CANARY, canary));
    }

    private static UUID pool(List<RouteTarget> targets, long key, UUID unavailable) {
        return WeightedSplitter.choose(targets, key, pool -> !pool.equals(unavailable)).orElseThrow().poolId();
    }
}
