package uz.osoncode.zeebeorch.orchestrator.feature.access.entity;

import java.io.Serializable;
import java.security.Principal;
import java.util.HashSet;
import java.util.Set;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.PrincipalType;

/**
 * Who signed in. Kept in the session, so it holds no permissions: those are read again for every request, and taking
 * one away works at once.
 *
 * @param type      the kind of principal.
 * @param id        its id.
 * @param name      its display name.
 * @param oidcRoles roles given by the identity provider.
 */
public record Identity(PrincipalType type, String id, String name, Set<String> oidcRoles) implements Principal, Serializable {

    public Identity {
        // a serialisable copy
        oidcRoles = new HashSet<>(oidcRoles);
    }

    @Override
    public String getName() {
        return name;
    }
}
