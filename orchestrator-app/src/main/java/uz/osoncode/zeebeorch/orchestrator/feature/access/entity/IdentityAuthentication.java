package uz.osoncode.zeebeorch.orchestrator.feature.access.entity;

import java.util.List;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;

/** A signed-in principal, as Spring Security sees it. */
public final class IdentityAuthentication extends AbstractAuthenticationToken {

    private final Identity identity;

    public IdentityAuthentication(Identity identity) {
        super(List.<GrantedAuthority>of());
        this.identity = identity;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public Identity getPrincipal() {
        return identity;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof IdentityAuthentication that && identity.equals(that.identity);
    }

    @Override
    public int hashCode() {
        return identity.hashCode();
    }
}
