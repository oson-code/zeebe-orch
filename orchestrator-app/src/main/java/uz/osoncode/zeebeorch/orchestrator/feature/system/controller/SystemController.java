package uz.osoncode.zeebeorch.orchestrator.feature.system.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.orchestrator.feature.system.dto.SystemView;
import uz.osoncode.zeebeorch.orchestrator.feature.system.service.SystemService;

@RestController
@RequiredArgsConstructor
public class SystemController {

    private final SystemService system;

    @GetMapping("/v1/system")
    public SystemView describe() {
        return system.describe();
    }
}
