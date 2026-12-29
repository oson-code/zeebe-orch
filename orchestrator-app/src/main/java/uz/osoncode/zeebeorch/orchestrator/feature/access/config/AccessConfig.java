package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.CallerService;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.PasswordAuthenticator;

/** Who may reach what. Permissions per environment, tenant and job type are checked in the services. */
@Configuration
@EnableConfigurationProperties(AccessProperties.class)
public class AccessConfig implements WebMvcConfigurer {

    private final ObjectProvider<CallerService> callers;

    public AccessConfig(ObjectProvider<CallerService> callers) {
        this.callers = callers;
    }

    @Bean
    static PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    AuthenticationManager authenticationManager(PasswordAuthenticator passwords) {
        return new ProviderManager(passwords);
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, BearerTokens tokens, AuthenticationManager manager, SecurityContextRepository contexts, JsonMapper json,
                                            ObjectProvider<OidcSupport> oidc) throws Exception {
        UnauthenticatedEntryPoint entryPoint = new UnauthenticatedEntryPoint(json);
        // as the parent and not as the manager itself: that would drop the provider which single sign-on adds
        http.getSharedObject(AuthenticationManagerBuilder.class).parentAuthenticationManager(manager);
        http.authorizeHttpRequests(requests -> requests
                        .requestMatchers("/v1/auth/methods", "/v1/auth/login", "/v1/translations/**", "/oauth2/**", "/login/oauth2/**", "/error").permitAll()
                        .requestMatchers(EndpointRequest.toAnyEndpoint()).permitAll()
                        .anyRequest().authenticated())
                .securityContext(context -> context.securityContextRepository(contexts))
                // A page on another site cannot add an Authorization header, so only cookie sessions need the token.
                // Browsers never store Basic credentials for us, because we never ask for them with WWW-Authenticate.
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers(request -> request.getHeader(HttpHeaders.AUTHORIZATION) != null))
                .httpBasic(basic -> basic.authenticationEntryPoint(entryPoint).securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPoint))
                .addFilterBefore(new BearerTokenFilter(tokens, entryPoint), BasicAuthenticationFilter.class)
                .formLogin(form -> form.disable()).logout(logout -> logout.disable()).requestCache(cache -> cache.disable());
        OidcSupport support = oidc.getIfAvailable();
        if (support != null) {
            support.enableLogin(http, contexts);
        }
        return http.build();
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new CallerArgumentResolver(callers));
    }
}
