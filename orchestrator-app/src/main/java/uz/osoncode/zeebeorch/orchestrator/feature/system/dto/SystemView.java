package uz.osoncode.zeebeorch.orchestrator.feature.system.dto;

import java.util.List;

/** What this installation has to offer. */
public record SystemView(List<EnvironmentView> environments, List<TransportView> transports, String traceUrl, String logsUrl) {

    /** A Camunda environment. */
    public record EnvironmentView(String name, String operateUrl) {
    }

    /** A broker. */
    public record TransportView(String name, boolean healthy, boolean standard) {
    }
}
