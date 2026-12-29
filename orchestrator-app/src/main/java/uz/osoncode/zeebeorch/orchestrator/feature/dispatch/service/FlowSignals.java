package uz.osoncode.zeebeorch.orchestrator.feature.dispatch.service;

import lombok.Getter;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.common.util.Signal;

/** Wakes background work as soon as there is something to do. */
@Component
@Getter
public class FlowSignals {

    private final Signal outbox = new Signal();
    private final Signal settle = new Signal();
    private final Signal locks = new Signal();
}
