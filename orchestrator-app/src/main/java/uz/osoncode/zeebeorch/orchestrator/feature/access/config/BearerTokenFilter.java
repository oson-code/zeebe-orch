package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.Identity;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.IdentityAuthentication;

/** Signs a request in by its bearer token: one of ours, or a JWT from the identity provider. Leaves no session behind. */
@RequiredArgsConstructor
class BearerTokenFilter extends OncePerRequestFilter {

    private final BearerTokens tokens;
    private final AuthenticationEntryPoint entryPoint;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (!BearerTokens.isBearer(header)) {
            chain.doFilter(request, response);
            return;
        }
        Optional<Identity> identity = tokens.identify(header);
        if (identity.isEmpty()) {
            entryPoint.commence(request, response, new BadCredentialsException("unknown or expired token"));
            return;
        }
        SecurityContextHolder.setContext(new SecurityContextImpl(new IdentityAuthentication(identity.get())));
        chain.doFilter(request, response);
    }
}
