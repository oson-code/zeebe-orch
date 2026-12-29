package uz.osoncode.zeebeorch.orchestrator.feature.access.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.config.AccessProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.access.config.OidcSupport;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.LoginRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.MeView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.SignInMethods;
import uz.osoncode.zeebeorch.orchestrator.feature.access.mapper.AccessMapper;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.CallerService;

/** Signing in and out with a browser. */
@RestController
@RequestMapping("/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthenticationManager manager;
    private final SecurityContextRepository contexts;
    private final AccessProperties properties;
    private final CallerService callers;
    private final AccessMapper mapper;

    @GetMapping("/methods")
    public SignInMethods methods() {
        return properties.oidcEnabled() ? new SignInMethods(properties.basicEnabled(), OidcSupport.LOGIN_PATH, properties.oidc().displayName()) : new SignInMethods(properties.basicEnabled(), null, null);
    }

    @PostMapping("/login")
    public MeView login(@Valid @RequestBody LoginRequest login, HttpServletRequest request, HttpServletResponse response) {
        Authentication signedIn = manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(login.username(), login.password()));
        // a new session id, so an id planted before the sign-in is worthless
        request.getSession();
        request.changeSessionId();
        SecurityContext context = new SecurityContextImpl(signedIn);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return mapper.toView(callers.current());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    @GetMapping("/me")
    public MeView me(Caller caller) {
        return mapper.toView(caller);
    }
}
