package uz.osoncode.zeebeorch.routing.conflict;

import java.text.MessageFormat;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import uz.osoncode.zeebeorch.routing.enums.ConflictCode;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;

/**
 * Decides whether a worker may join. The checks run from hardest to softest, so a caller without a grant learns
 * nothing about existing workers.
 */
public final class ConflictChecker {

    private ConflictChecker() {
    }

    /**
     * @param request  the worker that wants to join.
     * @param existing every known binding. The same worker id may appear with other job types.
     * @return the decision; never null.
     */
    public static ConflictDecision check(BindingRequest request, Collection<Binding> existing) {
        if (!request.granted()) {
            return ConflictDecision.refuse(ConflictCode.DENY_GRANT,
                    MessageFormat.format("no grant for job type {0} of tenant {1}", request.key().jobType(), request.key().tenantId()));
        }
        if (!request.capable()) {
            return ConflictDecision.refuse(ConflictCode.DENY_CAPABILITY,
                    MessageFormat.format("the worker lacks a capability job type {0} needs", request.key().jobType()));
        }
        Binding sameId = existing.stream().filter(binding -> binding.workerId().equals(request.workerId())).findFirst().orElse(null);
        if (sameId != null && !mayTakeOver(request, sameId)) {
            return ConflictDecision.refuse(ConflictCode.FENCE_REJECT,
                    MessageFormat.format("worker id {0} belongs to another owner", request.workerId()));
        }
        long ownerEpoch = sameId == null ? 1 : sameId.ownerEpoch() + 1;
        List<Binding> rivals = existing.stream().filter(binding -> rival(request, binding)).toList();
        ConflictCode worst = rivals.stream().map(rival -> compare(request, rival)).max(ConflictChecker::byStrictness).orElse(ConflictCode.ACCEPT);
        if (!worst.accepted()) {
            return ConflictDecision.refuse(worst, MessageFormat.format(
                    "job type {0} is already served by another {1} worker. Register as a canary, use a header route, or drain it first",
                    request.key().jobType(), rivals.getFirst().kind() == PoolKind.MANAGED ? "managed" : "self-registered"));
        }
        return new ConflictDecision(worst, ownerEpoch, "accepted");
    }

    private static boolean mayTakeOver(BindingRequest request, Binding sameId) {
        return sameId.owner().equals(request.owner())
                || Objects.equals(request.presentedOwnerEpoch(), sameId.ownerEpoch());
    }

    private static boolean rival(BindingRequest request, Binding binding) {
        return !binding.workerId().equals(request.workerId())
                && binding.state().dispatchable()
                && binding.key().equals(request.key())
                && binding.matcherKey().equals(request.matcherKey());
    }

    private static ConflictCode compare(BindingRequest request, Binding rival) {
        if (request.kind() != rival.kind()) {
            return request.canary() ? ConflictCode.SPLIT_BY_WEIGHT : ConflictCode.ROUTE_CONFLICT;
        }
        if (request.kind() == PoolKind.MANAGED) {
            return Objects.equals(request.versionId(), rival.versionId()) ? ConflictCode.MERGE_POOL : ConflictCode.SPLIT_BY_WEIGHT;
        }
        if (request.channel().equals(rival.channel())) {
            return ConflictCode.MERGE_POOL;
        }
        return request.canary() ? ConflictCode.SPLIT_BY_WEIGHT : ConflictCode.ROUTE_CONFLICT;
    }

    private static int byStrictness(ConflictCode left, ConflictCode right) {
        return Integer.compare(left.ordinal(), right.ordinal());
    }
}
