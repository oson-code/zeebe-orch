package uz.osoncode.zeebeorch.orchestrator.feature.gateway.service;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.text.MessageFormat;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.ledger.store.LeaseTokens;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.feature.audit.api.AuditApi;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.api.GatewayApi;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.config.GatewayProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.entity.CommandKey;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.entity.StoredCommand;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.enums.IdempotencyState;
import uz.osoncode.zeebeorch.orchestrator.feature.gateway.repository.IdempotencyRepository;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.client.CamundaRestClient;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.config.CamundaProperties;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.exception.CamundaUnavailableException;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.model.CamundaAnswer;

/** Gives callers Camunda's REST API without giving them Camunda's address or credentials. */
@Service
@RequiredArgsConstructor
public class GatewayService implements GatewayApi {

    private static final String DEFAULT_TENANT = "<default>";
    private static final String CONTENT_TYPE = "content-type";

    private final CamundaRestClient camunda;
    private final CamundaProperties environments;
    private final IdempotencyRepository commands;
    private final GatewayProperties properties;
    private final AuditApi audit;
    private final MeterRegistry metrics;

    public CamundaAnswer call(Caller caller, GatewayCall call) {
        CamundaProperties.Environment environment = Optional.ofNullable(environments.environments().get(call.environment()))
                .orElseThrow(() -> OrchestratorException.notFound(MessageFormat.format("environment {0}", call.environment())));
        GatewayRules.Need need = GatewayRules.check(call.request().api(), call.request().method(), call.path());
        boolean seesVariables = need.role() == Role.VIEWER && VariableFilter.isUsed(call.request().body());
        caller.require(seesVariables ? Role.OPERATOR : need.role(), call.environment(), call.tenantId(), null);
        if (need.area() != null && !environment.gatewayAreas().contains(need.area())) {
            throw new OrchestratorException(ErrorCode.DENY_GRANT, MessageFormat.format("the area {0} of Camunda''s API is closed; an administrator can open it in the configuration", need.area()));
        }
        if (need.command()) {
            audit.record(caller, "CAMUNDA_COMMAND", "ENVIRONMENT", call.environment(), Map.of("api", call.request().api().name(), "method", call.request().method(), "path", call.path(), "tenantId", call.tenantId() == null ? "" : call.tenantId()));
        }
        CamundaAnswer answer = need.command() && call.idempotencyKey() != null ? callOnce(caller, call) : send(call);
        metrics.counter("zeebe.orch.gateway.calls", "environment", call.environment(), "command", String.valueOf(need.command()), "status", String.valueOf(answer.status())).increment();
        return answer;
    }

    @Override
    public int deleteExpired() {
        return commands.deleteExpired();
    }

    private CamundaAnswer callOnce(Caller caller, GatewayCall call) {
        CommandKey key = new CommandKey(call.environment(), caller.principal(), call.idempotencyKey());
        String hash = hash(call);
        if (!commands.start(key, hash, properties.keepIdempotencyKeys())) {
            return repeat(commands.find(key).orElseThrow(GatewayService::unknownOutcome), hash);
        }
        try {
            CamundaAnswer answer = send(call);
            byte[] body = answer.body().readAllBytes();
            remember(key, answer, body);
            return new CamundaAnswer(answer.status(), answer.headers(), new ByteArrayInputStream(body));
        } catch (CamundaUnavailableException e) {
            if (e.isNeverSent()) {
                commands.forget(key);
            }
            throw e;
        } catch (IOException e) {
            throw new CamundaUnavailableException("Camunda's answer broke off", false, e);
        }
    }

    /** After a server error nobody knows what happened, so the key stays used. Only "overloaded" means nothing was done. */
    private void remember(CommandKey key, CamundaAnswer answer, byte[] body) {
        if (answer.status() == HttpStatus.SERVICE_UNAVAILABLE.value() || answer.status() == HttpStatus.TOO_MANY_REQUESTS.value()) {
            commands.forget(key);
        } else if (answer.status() < HttpStatus.INTERNAL_SERVER_ERROR.value()) {
            commands.finish(key, answer.status(), answer.headers().get(CONTENT_TYPE), body);
        }
    }

    private static CamundaAnswer repeat(StoredCommand stored, String hash) {
        if (!stored.requestHash().equals(hash)) {
            throw OrchestratorException.conflict("this Idempotency-Key was used for a different request");
        }
        if (stored.state() == IdempotencyState.STARTED) {
            throw unknownOutcome();
        }
        Map<String, String> headers = stored.contentType() == null ? Map.of() : Map.of(CONTENT_TYPE, stored.contentType());
        return new CamundaAnswer(stored.statusCode(), headers, new ByteArrayInputStream(stored.body()));
    }

    private CamundaAnswer send(GatewayCall call) {
        return camunda.send(call.environment(), loginTenant(call), call.request());
    }

    /** Camunda itself keeps tenants apart, so a tenant's call must use the sign-in of that tenant. */
    private String loginTenant(GatewayCall call) {
        if (call.tenantId() == null || camunda.hasTenantLogin(call.environment(), call.tenantId())) {
            return call.tenantId();
        }
        if (DEFAULT_TENANT.equals(call.tenantId()) && environments.environments().get(call.environment()).tenants().isEmpty()) {
            return null;
        }
        throw new OrchestratorException(ErrorCode.DENY_GRANT, MessageFormat.format("no Camunda sign-in is configured for tenant {0}", call.tenantId()));
    }

    private static String hash(GatewayCall call) {
        String body = Base64.getEncoder().encodeToString(call.request().body());
        return LeaseTokens.fingerprint(MessageFormat.format("{0} {1}{2} {3} {4}", call.request().method(), call.request().api().path(), call.request().pathAndQuery(), call.tenantId(), body));
    }

    private static OrchestratorException unknownOutcome() {
        return new OrchestratorException(ErrorCode.OUTCOME_UNKNOWN, "a command with this Idempotency-Key was sent and has no answer. Look in Camunda whether it took effect");
    }
}
