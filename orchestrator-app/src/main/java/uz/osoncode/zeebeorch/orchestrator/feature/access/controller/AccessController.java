package uz.osoncode.zeebeorch.orchestrator.feature.access.controller;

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
import uz.osoncode.zeebeorch.orchestrator.common.web.Created;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.Caller;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateGrantRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateTokenRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreateUserRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.CreatedToken;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.GrantView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.TokenView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.UpdateUserRequest;
import uz.osoncode.zeebeorch.orchestrator.feature.access.dto.UserView;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.TokenService;
import uz.osoncode.zeebeorch.orchestrator.feature.access.service.UserService;

/** Users, tokens and permissions. */
@RestController
@RequestMapping("/v1")
@RequiredArgsConstructor
public class AccessController {

    private final UserService users;
    private final TokenService tokens;

    @GetMapping("/users")
    public List<UserView> users(Caller caller) {
        return users.list(caller);
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public Created createUser(Caller caller, @Valid @RequestBody CreateUserRequest request) {
        return new Created(users.create(caller, request));
    }

    @PutMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateUser(Caller caller, @PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        users.update(caller, id, request);
    }

    @GetMapping("/grants")
    public List<GrantView> grants(Caller caller) {
        return users.grants(caller);
    }

    @PostMapping("/grants")
    @ResponseStatus(HttpStatus.CREATED)
    public Created grant(Caller caller, @Valid @RequestBody CreateGrantRequest request) {
        return new Created(users.grant(caller, request));
    }

    @DeleteMapping("/grants/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeGrant(Caller caller, @PathVariable UUID id) {
        users.revokeGrant(caller, id);
    }

    @GetMapping("/tokens")
    public List<TokenView> tokens(Caller caller) {
        return tokens.list(caller);
    }

    @PostMapping("/tokens")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedToken createToken(Caller caller, @Valid @RequestBody CreateTokenRequest request) {
        return tokens.create(caller, request);
    }

    @DeleteMapping("/tokens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeToken(Caller caller, @PathVariable UUID id) {
        tokens.revoke(caller, id);
    }
}
