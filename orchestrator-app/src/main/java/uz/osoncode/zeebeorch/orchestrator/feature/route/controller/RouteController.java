package uz.osoncode.zeebeorch.orchestrator.feature.route.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.orchestrator.common.web.Created;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.route.api.Guardrail;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.CreateOverrideRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.CreateRouteRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.OverrideView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.PoolView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.RouteView;
import uz.osoncode.zeebeorch.orchestrator.feature.route.dto.UpdateRouteRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.route.service.PoolService;
import uz.osoncode.zeebeorch.orchestrator.feature.route.service.RouteService;

/** Routes, pools and pins. */
@RestController
@RequestMapping("/v1")
@RequiredArgsConstructor
public class RouteController {

    private final RouteService routes;
    private final PoolService pools;

    @GetMapping("/routes")
    public List<RouteView> routes(Caller caller) {
        return routes.list(caller);
    }

    @PostMapping("/routes")
    @ResponseStatus(HttpStatus.CREATED)
    public Created createRoute(Caller caller, @Valid @RequestBody CreateRouteRequest request) {
        return new Created(routes.create(caller, request));
    }

    @PutMapping("/routes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateRoute(Caller caller, @PathVariable UUID id, @Valid @RequestBody UpdateRouteRequest request) {
        routes.update(caller, id, request);
    }

    @DeleteMapping("/routes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRoute(Caller caller, @PathVariable UUID id) {
        routes.delete(caller, id);
    }

    @PutMapping("/routes/{id}/guardrail")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void saveGuardrail(Caller caller, @PathVariable UUID id, @Valid @RequestBody Guardrail guardrail) {
        routes.saveGuardrail(caller, id, guardrail);
    }

    @GetMapping("/route-overrides")
    public List<OverrideView> overrides(Caller caller) {
        return routes.overrides(caller);
    }

    @PostMapping("/route-overrides")
    @ResponseStatus(HttpStatus.CREATED)
    public Created createOverride(Caller caller, @Valid @RequestBody CreateOverrideRequest request) {
        return new Created(routes.createOverride(caller, request));
    }

    @DeleteMapping("/route-overrides/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteOverride(Caller caller, @PathVariable UUID id) {
        routes.deleteOverride(caller, id);
    }

    @GetMapping("/pools")
    public List<PoolView> pools(Caller caller) {
        return pools.list(caller);
    }

    @PostMapping("/pools/{id}/drain")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void drainPool(Caller caller, @PathVariable UUID id) {
        pools.changeDesiredState(caller, id, DesiredState.DRAINING);
    }

    @PostMapping("/pools/{id}/resume")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resumePool(Caller caller, @PathVariable UUID id) {
        pools.changeDesiredState(caller, id, DesiredState.RUNNING);
    }
}
