package uz.osoncode.zeebeorch.orchestrator.feature.gateway.api;

/** What other features may do with the Camunda gateway. */
public interface GatewayApi {

    /** Forgets stored answers that are too old to be repeated. */
    int deleteExpired();
}
