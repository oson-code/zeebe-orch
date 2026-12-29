package uz.osoncode.zeebeorch.orchestrator.feature.worker.service;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.api.worker.RegisterRequest;
import uz.osoncode.zeebeorch.ledger.store.LeaseTokens;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.PoolRequest;
import uz.osoncode.zeebeorch.orchestrator.integration.broker.client.BrokerProducers;
import uz.osoncode.zeebeorch.routing.enums.PoolKind;
import uz.osoncode.zeebeorch.routing.model.Route;
import uz.osoncode.zeebeorch.routing.model.RouteKey;

/** Names the channels of workers that did not choose one. */
@Component
@RequiredArgsConstructor
public class ChannelPlanner {

    // Kafka allows 249 characters
    private static final int MAX_NAME = 200;
    private static final int HASH_LENGTH = 10;

    private final BrokerProducers brokers;

    /** @return the pools a worker wants to join, one per job type. */
    public List<PlannedBinding> plan(Caller caller, RegisterRequest request) {
        RegisterRequest.ChannelRequest channel = request.channel();
        if (request.canary() && (channel == null || channel.destination() == null)) {
            throw OrchestratorException.invalid("a canary needs its own channel.destination, or it would share the messages of the version it runs beside");
        }
        String transport = channel == null ? brokers.getDefaultTransport() : channel.transport();
        brokers.get(transport);
        return request.jobTypes().stream().map(binding -> {
            Map<String, String> matchers = binding.headerMatchers() == null ? Map.of() : binding.headerMatchers();
            RouteKey key = new RouteKey(request.environment(), request.tenantId(), binding.jobType());
            String matcherKey = Route.matcherKey(matchers);
            String destination = channel == null || channel.destination() == null ? name(key, matcherKey) : channel.destination();
            // Kafka moves the work of a whole group when one member comes or goes, so job types must not share a group
            String group = channel == null || channel.consumerGroup() == null ? destination : channel.consumerGroup();
            return new PlannedBinding(new PoolRequest(key, PoolKind.SELF_REGISTERED, null, transport, destination, group), matchers, matcherKey,
                    caller.may(Role.WORKER, key.environment(), key.tenantId(), key.jobType()));
        }).toList();
    }

    /** @return a name every broker accepts. A hash is added when the plain name would lose something. */
    public String name(RouteKey key, String variant) {
        String wanted = MessageFormat.format("zo.{0}.{1}.{2}", key.environment(), "<default>".equals(key.tenantId()) ? "default" : key.tenantId(), key.jobType());
        String safe = wanted.replaceAll("[^A-Za-z0-9._-]", "-");
        boolean exact = safe.equals(wanted) && variant.isEmpty() && safe.length() <= MAX_NAME;
        String hash = LeaseTokens.fingerprint(MessageFormat.format("{0}|{1}|{2}|{3}", key.environment(), key.tenantId(), key.jobType(), variant)).substring(0, HASH_LENGTH);
        return exact ? safe : MessageFormat.format("{0}.{1}", safe.substring(0, Math.min(safe.length(), MAX_NAME)), hash);
    }
}
