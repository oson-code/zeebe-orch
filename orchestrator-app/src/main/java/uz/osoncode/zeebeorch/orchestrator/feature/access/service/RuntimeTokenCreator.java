package uz.osoncode.zeebeorch.orchestrator.feature.access.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import uz.osoncode.zeebeorch.orchestrator.feature.access.config.AccessProperties;

/** Accepts the token that the settings give to the runtimes, so that a new installation works without a manual step. */
@Component
@RequiredArgsConstructor
public class RuntimeTokenCreator implements ApplicationRunner {

    private final AccessProperties properties;
    private final TokenService tokens;

    @Override
    public void run(ApplicationArguments arguments) {
        if (StringUtils.hasText(properties.runtimeToken())) {
            tokens.acceptRuntimes(properties.runtimeToken());
        }
    }
}
