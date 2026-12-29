package uz.osoncode.zeebeorch.routing.conflict;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import uz.osoncode.zeebeorch.routing.enums.ConflictCode;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

class ConflictCheckerTest {

    private static final RouteKey KEY = new RouteKey("local", "<default>", "charge-card");
    private static final Channel CHANNEL = new Channel("redis", "jobs", "g");
    private static final Channel OTHER_CHANNEL = new Channel("redis", "jobs-2", "g");

    private final Binding self = new Binding("w1", "alice", 3, PoolKind.SELF_REGISTERED, KEY, "", CHANNEL, null, WorkerState.ACTIVE);
    private final Binding managed = new Binding("m1", "runtime", 1, PoolKind.MANAGED, KEY, "", OTHER_CHANNEL, "v1", WorkerState.ACTIVE);

    @Test
    void shouldAccept_whenNothingElseServesTheJobType() {
        ConflictDecision decision = ConflictChecker.check(selfRequest("w9", "bob", CHANNEL, false), List.of());

        assertThat(decision.code()).isEqualTo(ConflictCode.ACCEPT);
        assertThat(decision.ownerEpoch()).isEqualTo(1);
    }

    @Test
    void shouldRejectWithRouteConflict_whenSelfRegisteredMeetsManaged() {
        ConflictDecision decision = ConflictChecker.check(selfRequest("w9", "bob", CHANNEL, false), List.of(managed));

        assertThat(decision.code()).isEqualTo(ConflictCode.ROUTE_CONFLICT);
        assertThat(decision.code().httpStatus()).isEqualTo(409);
    }

    @Test
    void shouldRejectWithRouteConflict_whenManagedMeetsSelfRegistered() {
        assertThat(ConflictChecker.check(managedRequest("v1", false), List.of(self)).code()).isEqualTo(ConflictCode.ROUTE_CONFLICT);
    }

    @Test
    void shouldAllowBothKinds_whenTheNewcomerIsACanaryOrOnAHeaderRoute() {
        assertThat(ConflictChecker.check(managedRequest("v1", true), List.of(self)).code()).isEqualTo(ConflictCode.SPLIT_BY_WEIGHT);
        BindingRequest onHeaderRoute = new BindingRequest("w9", "bob", null, PoolKind.SELF_REGISTERED, KEY, "region=eu", CHANNEL, null, false, true, true);
        assertThat(ConflictChecker.check(onHeaderRoute, List.of(managed)).code()).isEqualTo(ConflictCode.ACCEPT);
    }

    @Test
    void shouldMergeOnTheSameChannel_andRejectAnotherChannel() {
        assertThat(ConflictChecker.check(selfRequest("w2", "bob", CHANNEL, false), List.of(self)).code()).isEqualTo(ConflictCode.MERGE_POOL);
        assertThat(ConflictChecker.check(selfRequest("w2", "bob", OTHER_CHANNEL, false), List.of(self)).code()).isEqualTo(ConflictCode.ROUTE_CONFLICT);
    }

    @Test
    void shouldSplitTwoManagedVersions_andMergeHostsOfOneVersion() {
        assertThat(ConflictChecker.check(managedRequest("v2", false), List.of(managed)).code()).isEqualTo(ConflictCode.SPLIT_BY_WEIGHT);
        assertThat(ConflictChecker.check(managedRequest("v1", false), List.of(managed)).code()).isEqualTo(ConflictCode.MERGE_POOL);
    }

    @Test
    void shouldReportTheStrictestResult_whenSeveralWorkersExist() {
        assertThat(ConflictChecker.check(selfRequest("w2", "bob", CHANNEL, false), List.of(self, managed)).code()).isEqualTo(ConflictCode.ROUTE_CONFLICT);
    }

    @Test
    void shouldDenyBeforeAnythingElse_whenGrantOrCapabilityIsMissing() {
        BindingRequest noGrant = new BindingRequest("w1", "mallory", null, PoolKind.SELF_REGISTERED, KEY, "", CHANNEL, null, false, false, false);
        BindingRequest notCapable = new BindingRequest("w1", "mallory", null, PoolKind.SELF_REGISTERED, KEY, "", CHANNEL, null, false, true, false);

        assertThat(ConflictChecker.check(noGrant, List.of(self)).code().httpStatus()).isEqualTo(403);
        assertThat(ConflictChecker.check(notCapable, List.of(self)).code().httpStatus()).isEqualTo(422);
    }

    @Test
    void shouldFenceAStrangerUsingAKnownWorkerId_unlessItKnowsTheOwnerEpoch() {
        assertThat(ConflictChecker.check(selfRequest("w1", "mallory", CHANNEL, false), List.of(self)).code()).isEqualTo(ConflictCode.FENCE_REJECT);
        BindingRequest stale = new BindingRequest("w1", "bob", 2L, PoolKind.SELF_REGISTERED, KEY, "", CHANNEL, null, false, true, true);
        BindingRequest valid = new BindingRequest("w1", "bob", 3L, PoolKind.SELF_REGISTERED, KEY, "", CHANNEL, null, false, true, true);

        assertThat(ConflictChecker.check(stale, List.of(self)).code()).isEqualTo(ConflictCode.FENCE_REJECT);
        assertThat(ConflictChecker.check(valid, List.of(self)).ownerEpoch()).isEqualTo(4);
    }

    @Test
    void shouldRaiseTheOwnerEpoch_whenTheSameOwnerRestarts() {
        ConflictDecision decision = ConflictChecker.check(selfRequest("w1", "alice", CHANNEL, false), List.of(self));

        assertThat(decision.code()).isEqualTo(ConflictCode.ACCEPT);
        assertThat(decision.ownerEpoch()).isEqualTo(4);
    }

    @Test
    void shouldIgnoreWorkers_thatAreLeaving() {
        Binding draining = new Binding("m1", "runtime", 1, PoolKind.MANAGED, KEY, "", OTHER_CHANNEL, "v1", WorkerState.DRAINING);

        assertThat(ConflictChecker.check(selfRequest("w9", "bob", CHANNEL, false), List.of(draining)).code()).isEqualTo(ConflictCode.ACCEPT);
    }

    private static BindingRequest selfRequest(String id, String owner, Channel channel, boolean canary) {
        return new BindingRequest(id, owner, null, PoolKind.SELF_REGISTERED, KEY, "", channel, null, canary, true, true);
    }

    private static BindingRequest managedRequest(String version, boolean canary) {
        return new BindingRequest("m9", "runtime", null, PoolKind.MANAGED, KEY, "", new Channel("redis", "m9", "g"), version, canary, true, true);
    }
}
