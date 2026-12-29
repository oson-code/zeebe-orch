package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import java.text.MessageFormat;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.ledger.store.SettleStore;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteApi;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RouteSettings;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.RoutingState;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaEnvironments;
import uz.osoncode.zeebeorch.routing.enums.TargetRole;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteOverride;
import uz.osoncode.zeebeorch.routing.model.RouteTarget;
import uz.osoncode.zeebeorch.zeebe.job.PollKey;
import uz.osoncode.zeebeorch.zeebe.job.PollSpec;
import uz.osoncode.zeebeorch.zeebe.poll.PollerManager;

/** Fetches exactly the job types that some worker can take now. */
@Service
@RequiredArgsConstructor
public class PollerPlanner {

    private static final Set<String> WAITING_ANSWERS = Set.of("waiting answers");

    private final RouteApi routes;
    private final PollerManager pollers;
    private final SettleStore commands;
    private final CamundaEnvironments environments;

    /** @return 0, so that the next look waits for its regular time. */
    public int apply() {
        RoutingState state = routes.refresh();
        Map<PollKey, Need> wanted = plan(state);
        // an answer that Zeebe takes only after a new offer needs that offer, even when all workers are gone
        commands.typesWaitingForAnOffer().stream().map(type -> new PollKey(type.environment(), type.tenantId(), type.jobType()))
                .forEach(key -> wanted.computeIfAbsent(key, absent -> new Need(WAITING_ANSWERS, spec(absent, state))));
        // an environment can disappear from the configuration while its routes stay
        wanted.keySet().removeIf(key -> !environments.names().contains(key.environment()));
        apply(wanted);
        return 0;
    }

    /** Other jobs can come along, and a worker may be back by then, so this fetches what the routes ask for. */
    private static PollSpec spec(PollKey key, RoutingState state) {
        return state.routes().stream().filter(route -> key(route).equals(key)).map(route -> new Need(WAITING_ANSWERS, spec(state.settings().get(route.id())))).reduce(Need::with)
                .map(Need::spec).orElseGet(() -> spec(RouteSettings.DEFAULTS));
    }

    private static PollSpec spec(RouteSettings settings) {
        return new PollSpec(Duration.ofSeconds(settings.zeebeTimeoutSeconds()), settings.fetchVariables(), settings.streamEnabled());
    }

    private static PollKey key(Route route) {
        return new PollKey(route.key().environment(), route.key().tenantId(), route.key().jobType());
    }

    private void apply(Map<PollKey, Need> wanted) {
        for (PollKey key : pollers.active()) {
            Set<String> users = wanted.containsKey(key) ? wanted.get(key).users() : Set.of();
            pollers.users(key).stream().filter(user -> !users.contains(user)).forEach(user -> pollers.release(key, user));
        }
        wanted.forEach((key, need) -> need.users().forEach(user -> pollers.acquire(key, user, need.spec())));
    }

    /**
     * What to fetch for one job type.
     *
     * @param users one id per worker and pool that wants the jobs.
     * @param spec  how to fetch.
     */
    record Need(Set<String> users, PollSpec spec) {

        Need with(Need other) {
            Set<String> all = new TreeSet<>(users);
            all.addAll(other.users());
            Duration lock = spec.lock().compareTo(other.spec().lock()) >= 0 ? spec.lock() : other.spec().lock();
            return new Need(all, new PollSpec(lock, variables(other), spec.stream() || other.spec().stream()));
        }

        /** An empty list asks for all variables, so it wins. */
        private List<String> variables(Need other) {
            if (spec.fetchVariables().isEmpty() || other.spec().fetchVariables().isEmpty()) {
                return List.of();
            }
            return Stream.concat(spec.fetchVariables().stream(), other.spec().fetchVariables().stream()).distinct().sorted().toList();
        }
    }

    static Map<PollKey, Need> plan(RoutingState state) {
        Map<PollKey, Need> wanted = new HashMap<>();
        for (Route route : state.routes()) {
            Set<String> users = usablePools(route, state).filter(state::available)
                    .flatMap(pool -> state.pools().get(pool).workers().stream().map(worker -> MessageFormat.format("{0}/{1}", pool, worker))).collect(Collectors.toCollection(TreeSet::new));
            if (!users.isEmpty()) {
                wanted.merge(key(route), new Need(users, spec(state.settings().get(route.id()))), Need::with);
            }
        }
        return wanted;
    }

    /** Shadow pools and pools without traffic don't count: jobs fetched for them would have nowhere to go. */
    private static Stream<UUID> usablePools(Route route, RoutingState state) {
        Stream<UUID> targets = route.targets().stream()
                .filter(target -> target.role().weighted() ? target.weightBp() > 0 : target.role() == TargetRole.FALLBACK && route.allowFallback()).map(RouteTarget::poolId);
        return Stream.concat(targets, state.snapshot().overrides(route.key()).stream().map(RouteOverride::poolId));
    }
}
