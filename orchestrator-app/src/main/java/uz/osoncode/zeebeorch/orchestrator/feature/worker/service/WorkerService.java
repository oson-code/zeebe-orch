package uz.osoncode.zeebeorch.orchestrator.feature.worker.service;

import io.micrometer.core.instrument.MeterRegistry;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.api.worker.RegisterResponse;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatRequest;
import uz.osoncode.zeebeorch.api.worker.WorkerHeartbeatResponse;
import uz.osoncode.zeebeorch.ledger.store.DispatchLedger;
import uz.osoncode.zeebeorch.ledger.store.RecoveryStore;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolState;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.api.WorkerApi;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.config.WorkerProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.dto.WorkerView;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.entity.WorkerEntity;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.enums.DrainReason;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.mapper.WorkerMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.worker.repository.WorkerRepository;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.routing.conflict.Binding;
import uz.osoncode.zeebeorch.routing.conflict.ConflictChecker;
import uz.osoncode.zeebeorch.routing.conflict.ConflictDecision;
import uz.osoncode.zeebeorch.routing.enums.ConflictCode;
import uz.osoncode.zeebeorch.routing.enums.WorkerState;
import uz.osoncode.zeebeorch.routing.lifecycle.LifecyclePolicy;
import uz.osoncode.zeebeorch.routing.lifecycle.WorkerLifecycle;
import uz.osoncode.zeebeorch.routing.lifecycle.WorkerSnapshot;
import uz.osoncode.zeebeorch.routing.model.RouteKey;
import uz.osoncode.zeebeorch.transport.adapter.Destination;

/** Registers workers and moves them through their lifecycle. */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkerService implements WorkerApi {

    private static final Comparator<PlannedBinding> LOCK_ORDER = Comparator.comparing((PlannedBinding planned) -> planned.pool().key().jobType()).thenComparing(PlannedBinding::matcherKey);
    private static final SecureRandom RANDOM = new SecureRandom();
    // JavaScript and many JSON libraries lose digits above 2^53
    private static final long LARGEST_FIRST_EPOCH = 1L << 52;

    private final WorkerRepository workers;
    private final WorkerMapper mapper;
    private final ChannelPlanner channels;
    private final RouteApi routes;
    private final AuditApi audit;
    private final DispatchLedger ledger;
    private final RecoveryStore recovery;
    private final BrokerProducers brokers;
    private final CamundaEnvironments environments;
    private final WorkerProperties properties;
    private final LifecyclePolicy policy;
    private final TransactionTemplate transactions;
    private final MeterRegistry metrics;

    public RegisterResponse register(Caller caller, RegisterRequest request) {
        environments.jobs(request.environment());
        return join(caller, request, channels.plan(caller, request));
    }

    @Override
    public RegisterResponse registerManaged(Caller caller, String workerId, PoolRequest pool, Map<String, String> metadata) {
        RouteKey key = pool.key();
        // managed versions always run beside whatever exists: a person decides about their traffic
        RegisterRequest request = new RegisterRequest(workerId, key.environment(), key.tenantId(), List.of(new RegisterRequest.JobTypeBinding(key.jobType(), Map.of())), null, List.of(), true, null, metadata);
        return join(caller, request, List.of(new PlannedBinding(pool, Map.of(), "", caller.may(Role.RUNTIME, key.environment(), key.tenantId(), key.jobType()))));
    }

    /** Creates the channels first: a broker call has no place in a database transaction, and repeating it is harmless. */
    private RegisterResponse join(Caller caller, RegisterRequest request, List<PlannedBinding> planned) {
        planned.stream().filter(PlannedBinding::granted)
                .forEach(binding -> brokers.get(binding.pool().transport()).ensureDestination(new Destination(binding.pool().destination(), binding.pool().consumerGroup())));
        RegisterResponse response = transactions.execute(tx -> store(caller, request, planned));
        log.info("worker registered: worker={}, environment={}, tenant={}, jobTypes={}", request.workerId(), request.environment(), request.tenantId(), planned.size());
        return response;
    }

    private RegisterResponse store(Caller caller, RegisterRequest request, List<PlannedBinding> planned) {
        workers.lock(request.workerId());
        List<PlannedBinding> ordered = planned.stream().sorted(LOCK_ORDER).toList();
        ordered.forEach(binding -> routes.lock(binding.pool().key()));
        List<Binding> existing = workers.findBindings(request.workerId(), request.environment(), request.tenantId(), planned.stream().map(binding -> binding.pool().key().jobType()).toList());
        Map<PlannedBinding, ConflictCode> decisions = new LinkedHashMap<>();
        ordered.forEach(binding -> decisions.put(binding, decide(caller, request, binding, existing)));

        long ownerEpoch = nextOwnerEpoch(request.workerId());
        List<UUID> before = workers.findPools(request.workerId());
        workers.save(request, caller.principal(), ownerEpoch);
        List<RegisterResponse.Subscription> subscriptions = new ArrayList<>();
        decisions.forEach((binding, decision) -> {
            UUID poolId = routes.ensurePool(binding.pool());
            routes.attachPool(caller, binding.pool().key(), binding.headerMatchers(), poolId, decision);
            subscriptions.add(mapper.toSubscription(binding, poolId, decision));
        });
        List<UUID> pools = subscriptions.stream().map(RegisterResponse.Subscription::poolId).toList();
        workers.replaceBindings(request.workerId(), pools);
        before.stream().filter(pool -> !pools.contains(pool)).forEach(routes::poolChanged);
        audit.record(caller, "WORKER_REGISTERED", "WORKER", request.workerId(), Map.of("pools", pools));
        return new RegisterResponse(request.workerId(), ownerEpoch, (int) properties.heartbeatInterval().toSeconds(), subscriptions);
    }

    /** Begins at random, because whoever knows the current number may take the id over with another token. */
    private long nextOwnerEpoch(String workerId) {
        return workers.lastOwnerEpoch(workerId).map(last -> last + 1).orElseGet(() -> RANDOM.nextLong(1, LARGEST_FIRST_EPOCH));
    }

    private ConflictCode decide(Caller caller, RegisterRequest request, PlannedBinding binding, List<Binding> existing) {
        List<String> required = routes.requiredCapabilities(binding.pool().key(), binding.headerMatchers());
        boolean capable = request.capabilities() == null ? required.isEmpty() : request.capabilities().containsAll(required);
        ConflictDecision decision = ConflictChecker.check(mapper.toBindingRequest(caller, request, binding, capable), existing);
        metrics.counter("zeebe.orch.registrations", "result", decision.code().name()).increment();
        if (!decision.code().accepted()) {
            throw new OrchestratorException(ErrorCode.valueOf(decision.code().name()), decision.detail());
        }
        return decision.code();
    }

    @Transactional
    public WorkerHeartbeatResponse heartbeat(Caller caller, String workerId, WorkerHeartbeatRequest request) {
        WorkerEntity worker = findOwned(caller, workerId);
        if (worker.ownerEpoch() != request.ownerEpoch()) {
            throw new OrchestratorException(ErrorCode.FENCE_REJECT, "another instance registered this worker id since");
        }
        WorkerState next = afterHeartbeat(worker);
        if (next.dispatchable()) {
            workers.noteHeartbeat(workerId, next);
        }
        if (next.dispatchable() && !worker.state().dispatchable()) {
            workers.findPools(workerId).forEach(routes::poolChanged);
        }
        return mapper.toHeartbeat(workers.findForUpdate(workerId).orElseThrow(), ledger.countHeldBy(workerId));
    }

    /** A worker drained only because it was silent is welcome again. That is the same as registering anew. */
    private static WorkerState afterHeartbeat(WorkerEntity worker) {
        boolean wasLost = worker.state() == WorkerState.DRAINING && worker.drainReason() == DrainReason.LOST;
        return wasLost ? WorkerState.ACTIVE : WorkerLifecycle.onHeartbeat(worker.state());
    }

    /** The worker leaves: it gets no new jobs and finishes what it has. */
    @Transactional
    public WorkerHeartbeatResponse leave(Caller caller, String workerId) {
        WorkerEntity worker = findOwned(caller, workerId);
        drain(worker, DrainReason.LEFT);
        return mapper.toHeartbeat(workers.findForUpdate(workerId).orElseThrow(), ledger.countHeldBy(workerId));
    }

    @Transactional
    public void drain(Caller caller, String workerId) {
        WorkerEntity worker = findManageable(caller, workerId);
        drain(worker, DrainReason.REQUESTED);
        audit.record(caller, "WORKER_DRAINED", "WORKER", workerId, Map.of());
    }

    /** Ends a worker at once. Its unfinished jobs are held for a person, or run again when marked safe. */
    @Transactional
    public void evict(Caller caller, String workerId) {
        WorkerEntity worker = findManageable(caller, workerId);
        if (worker.state() != WorkerState.EVICTED) {
            drain(worker, DrainReason.REQUESTED);
            evict(workerId);
        }
        audit.record(caller, "WORKER_EVICTED", "WORKER", workerId, Map.of());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public DesiredState requireUsable(Caller caller, String workerId) {
        WorkerEntity worker = findOwnedForShare(caller, workerId);
        if (!worker.state().mayUseLeases()) {
            throw new OrchestratorException(ErrorCode.STALE_LEASE, "the worker was evicted");
        }
        return mapper.desiredState(worker.state());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireOwned(Caller caller, String workerId) {
        findOwnedForShare(caller, workerId);
    }

    @Override
    public String channelName(RouteKey key, String variant) {
        return channels.name(key, variant);
    }

    @Override
    public void reconcile() {
        // heartbeats carry the time of the database, so this clock must not be a different one
        Instant now = workers.now();
        workers.findUnsettled().forEach(id -> transactions.executeWithoutResult(tx -> workers.findForUpdate(id).ifPresent(worker -> applyTime(worker, now))));
    }

    @Override
    public int deleteFinished() {
        return workers.deleteFinished(properties.keepFinished());
    }

    public List<WorkerView> list(Caller caller) {
        caller.requireAnywhere(Role.VIEWER);
        Map<UUID, PoolState> pools = routes.current().pools();
        return workers.findAll().stream().map(worker -> mapper.toView(worker, ledger.countHeldBy(worker.id()), poolsOf(worker.id(), pools)))
                .filter(view -> caller.may(Role.VIEWER, null, null, null) || view.pools().stream().anyMatch(pool -> caller.may(Role.VIEWER, pool.environment(), pool.tenantId(), pool.jobType()))).toList();
    }

    private void applyTime(WorkerEntity worker, Instant now) {
        WorkerSnapshot snapshot = new WorkerSnapshot(worker.state(), worker.lastHeartbeatAt(), worker.drainDeadline(), ledger.countHeldBy(worker.id()));
        WorkerLifecycle.reconcile(snapshot, policy, now).ifPresent(next -> {
            switch (next) {
                case DRAINING -> drain(worker, DrainReason.LOST);
                case EVICTED -> evict(worker.id());
                default -> workers.changeState(worker.id(), next);
            }
            log.info("worker state changed: worker={}, from={}, to={}", worker.id(), worker.state(), next);
        });
    }

    private void drain(WorkerEntity worker, DrainReason reason) {
        if (worker.state() == WorkerState.DRAINING || !worker.state().next().contains(WorkerState.DRAINING)) {
            return;
        }
        workers.startDrain(worker.id(), reason, reason == DrainReason.LOST ? policy.lostDrain() : properties.drainTimeout());
        workers.findPools(worker.id()).forEach(routes::poolChanged);
        if (ledger.countHeldBy(worker.id()) == 0) {
            workers.changeState(worker.id(), WorkerState.DRAINED);
        }
    }

    private void evict(String workerId) {
        workers.changeState(workerId, WorkerState.EVICTED);
        List<UUID> held = recovery.evict(workerId);
        metrics.counter("zeebe.orch.evictions").increment();
        log.warn("worker evicted: worker={}, unfinishedJobs={}", workerId, held.size());
    }

    private WorkerEntity findOwnedForShare(Caller caller, String workerId) {
        return workers.findForShare(workerId).filter(found -> found.owner().equals(caller.principal()))
                .orElseThrow(() -> new OrchestratorException(ErrorCode.FENCE_REJECT, "register this worker first"));
    }

    private WorkerEntity findOwned(Caller caller, String workerId) {
        return workers.findForUpdate(workerId).filter(worker -> worker.owner().equals(caller.principal()))
                .orElseThrow(() -> new OrchestratorException(ErrorCode.FENCE_REJECT, "no worker with this id was registered by this caller"));
    }

    private WorkerEntity findManageable(Caller caller, String workerId) {
        WorkerEntity worker = workers.findForUpdate(workerId).orElseThrow(() -> OrchestratorException.notFound("worker"));
        List<PoolState> pools = poolsOf(workerId, routes.current().pools());
        if (pools.isEmpty()) {
            caller.requireEverywhere(Role.OPERATOR);
        }
        pools.forEach(pool -> caller.require(Role.OPERATOR, pool.key().environment(), pool.key().tenantId(), pool.key().jobType()));
        return worker;
    }

    private List<PoolState> poolsOf(String workerId, Map<UUID, PoolState> pools) {
        return workers.findPools(workerId).stream().map(pools::get).filter(Objects::nonNull).toList();
    }
}
