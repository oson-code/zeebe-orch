package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.Identity;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.IdentityAuthentication;

/** Sign-in through an identity provider: with the browser, and with JWT bearer tokens. Exists only when enabled. */
@Slf4j
@Component
@ConditionalOnProperty("access.oidc.enabled")
public class OidcSupport {

    /** Where the browser starts to sign in. */
    public static final String LOGIN_PATH = "/oauth2/authorization/oidc";

    private final AccessProperties.Oidc settings;
    private final ClientRegistrationRepository registrations;
    private final JwtDecoder decoder;

    OidcSupport(AccessProperties properties) {
        settings = properties.oidc();
        registrations = new InMemoryClientRegistrationRepository(ClientRegistrations.fromIssuerLocation(settings.issuerUri()).registrationId("oidc")
                .clientId(settings.clientId()).clientSecret(settings.clientSecret()).scope("openid", "profile").build());
        decoder = decoder(settings);
    }

    void enableLogin(HttpSecurity http, SecurityContextRepository contexts) throws Exception {
        http.oauth2Login(login -> login.clientRegistrationRepository(registrations)
                .securityContextRepository(contexts)
                .successHandler((request, response, authentication) -> {
                    // keep only who it is: the provider's tokens have no business in our session table
                    OidcUser user = (OidcUser) authentication.getPrincipal();
                    SecurityContext context = new SecurityContextImpl(new IdentityAuthentication(identity(user.getSubject(), user.getPreferredUsername(), claims(user))));
                    SecurityContextHolder.setContext(context);
                    contexts.saveContext(context, request, response);
                    response.sendRedirect("/");
                })
                .failureHandler((request, response, failure) -> {
                    log.warn("sign-in through the identity provider failed: {}", failure.toString());
                    response.sendRedirect("/auth?failed");
                }));
    }

    Optional<Identity> authenticate(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            return Optional.of(identity(jwt.getSubject(), jwt.getClaimAsString("preferred_username"), jwt.getClaims()));
        } catch (JwtException e) {
            log.debug("a bearer token was refused", e);
            return Optional.empty();
        }
    }

    private Identity identity(String subject, String name, Map<String, Object> claims) {
        return new Identity(PrincipalType.OIDC_SUBJECT, subject, name == null ? subject : name, roles(claims));
    }

    /** The ID token may leave roles out, and the user info may have them. */
    private static Map<String, Object> claims(OidcUser user) {
        Map<String, Object> claims = new HashMap<>(user.getClaims());
        if (user.getUserInfo() != null) {
            claims.putAll(user.getUserInfo().getClaims());
        }
        return claims;
    }

    private Set<String> roles(Map<String, Object> claims) {
        Object value = claims;
        for (String level : settings.rolesClaim().split("\\.")) {
            value = value instanceof Map<?, ?> map ? map.get(level) : null;
        }
        return value instanceof Collection<?> list ? list.stream().map(String::valueOf).collect(Collectors.toSet()) : Set.of();
    }

    private static JwtDecoder decoder(AccessProperties.Oidc settings) {
        NimbusJwtDecoder decoder = JwtDecoders.fromIssuerLocation(settings.issuerUri());
        OAuth2TokenValidator<Jwt> audience = new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, found -> found != null && found.contains(settings.audience()));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(settings.issuerUri()), audience));
        return decoder;
    }
}
