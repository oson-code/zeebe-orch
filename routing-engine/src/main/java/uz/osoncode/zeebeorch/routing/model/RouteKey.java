package uz.osoncode.zeebeorch.routing.model;

import java.util.Objects;

/**
 * What a route is about.
 *
 * @param environment the Camunda environment.
 * @param tenantId    the Camunda tenant.
 * @param jobType     the BPMN job type.
 */
public record RouteKey(String environment, String tenantId, String jobType) {

    public RouteKey {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(jobType, "jobType");
    }
}
