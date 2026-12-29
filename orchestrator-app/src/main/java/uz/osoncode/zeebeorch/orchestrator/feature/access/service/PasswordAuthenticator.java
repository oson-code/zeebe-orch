package uz.osoncode.zeebeorch.orchestrator.feature.access.service;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;
import uz.osoncode.zeebeorch.orchestrator.feature.access.config.AccessProperties;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.Identity;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.IdentityAuthentication;
import uz.osoncode.zeebeorch.orchestrator.feature.access.entity.UserAccount;
import uz.osoncode.zeebeorch.orchestrator.feature.access.repository.UserRepository;

/** Checks user names and passwords, for the sign-in form and for the Basic header. */
@Service
public class PasswordAuthenticator implements AuthenticationProvider {

    // the same text for every reason, so nobody can find out which accounts exist
    private static final String REFUSED = "wrong user name or password, or the account is locked";

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final AccessProperties properties;
    private final String nobodysHash;

    public PasswordAuthenticator(UserRepository users, PasswordEncoder encoder, AccessProperties properties) {
        this.users = users;
        this.encoder = encoder;
        this.properties = properties;
        this.nobodysHash = encoder.encode(UUID.randomUUID().toString());
    }

    @Override
    public Authentication authenticate(Authentication attempt) {
        String password = String.valueOf(attempt.getCredentials());
        Optional<UserAccount> found = properties.basicEnabled() ? users.findByUsername(attempt.getName()) : Optional.empty();
        if (found.isEmpty()) {
            // the same check as for a real account, so that neither its time nor its errors tell the difference
            encoder.matches(password, nobodysHash);
            throw new BadCredentialsException(REFUSED);
        }
        UserAccount user = found.get();
        boolean correct = encoder.matches(password, user.passwordHash());
        // read after the slow check, or many attempts at once would all pass before the first of them is counted
        boolean locked = users.isLocked(user.id());
        if (!correct && !locked) {
            users.countFailure(user.id(), properties.lockout().attempts(), properties.lockout().duration());
        }
        if (!correct || locked || !user.enabled()) {
            throw new BadCredentialsException(REFUSED);
        }
        users.clearFailures(user.id());
        return new IdentityAuthentication(new Identity(PrincipalType.USER, user.id().toString(), user.username(), Set.of()));
    }

    @Override
    public boolean supports(Class<?> type) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
    }
}
