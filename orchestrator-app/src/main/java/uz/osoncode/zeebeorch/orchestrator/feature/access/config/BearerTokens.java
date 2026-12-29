package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.Identity;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.TokenService;

/** Finds out whose bearer token it is: one of ours, or a JWT from the identity provider. */
@Component
@RequiredArgsConstructor
class BearerTokens {

    private static final String BEARER = "Bearer ";

    private final TokenService tokens;
    private final ObjectProvider<OidcSupport> oidc;

    /** @param header the Authorization header, or null. */
    static boolean isBearer(String header) {
        return header != null && header.startsWith(BEARER);
    }

    Optional<Identity> identify(String header) {
        String token = header.substring(BEARER.length()).trim();
        if (token.startsWith(TokenService.PREFIX)) {
            return tokens.authenticate(token);
        }
        return Optional.ofNullable(oidc.getIfAvailable()).flatMap(provider -> provider.authenticate(token));
    }
}
