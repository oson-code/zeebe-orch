package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.api;

/** What other features may do with runs. */
public interface DispatchApi {

    /** Delivers stored answers now instead of at the next regular look. */
    void settleSoon();
}
