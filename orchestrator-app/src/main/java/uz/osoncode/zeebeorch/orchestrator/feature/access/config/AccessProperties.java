package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * How people sign in.
 *
 * @param basicEnabled whether people may sign in with a user name and password kept here.
 * @param firstAdmin   the first administrator, created when there are no users; or null.
 * @param runtimeToken a token for the runtimes that belong to this installation, so they can start together with it; or empty.
 *                     At least 32 characters after {@code zo_}. A new value replaces the old token.
 * @param lockout      protection against guessing passwords.
 * @param oidc         sign-in through an identity provider, or null.
 */
@Validated
@ConfigurationProperties("access")
public record AccessProperties(@DefaultValue("true") boolean basicEnabled, @Valid FirstAdmin firstAdmin,
                               @Pattern(regexp = "|zo_[A-Za-z0-9_-]{32,}", message = "must be zo_ and at least 32 letters or digits") String runtimeToken, @Valid @DefaultValue Lockout lockout, @Valid Oidc oidc) {

    /**
     * The first administrator.
     *
     * @param username the user name.
     * @param password the password; no account is created while it is empty.
     */
    public record FirstAdmin(@NotBlank String username, String password) {

        @Override
        public String toString() {
            return "FirstAdmin[hidden]";
        }
    }

    /**
     * Protection against guessing passwords.
     *
     * @param attempts wrong passwords in a row before the account is locked.
     * @param duration how long it stays locked.
     */
    public record Lockout(@DefaultValue("5") @Positive int attempts, @DefaultValue("15m") Duration duration) {
    }

    /**
     * An identity provider.
     *
     * @param enabled      whether to use it.
     * @param issuerUri    the issuer address, as in its tokens.
     * @param clientId     our client id there.
     * @param clientSecret our client secret there.
     * @param audience     the audience that bearer tokens must carry.
     * @param rolesClaim   the path of the claim that lists roles, with dots between levels.
     * @param adminRole    the provider's role whose members are administrators here, or empty. Other roles get their rights in the UI.
     * @param displayName  the text on the sign-in button.
     */
    public record Oidc(@DefaultValue("false") boolean enabled, String issuerUri, String clientId, String clientSecret, String audience,
                       @DefaultValue("realm_access.roles") String rolesClaim, String adminRole, @DefaultValue("Single sign-on") String displayName) {

        @Override
        public String toString() {
            return MessageFormat.format("Oidc[enabled={0}, issuerUri={1}]", enabled, issuerUri);
        }
    }

    /** @return whether one of these roles of the identity provider makes an administrator. */
    public boolean makesAdmin(Set<String> oidcRoles) {
        return oidcEnabled() && oidc.adminRole() != null && oidcRoles.contains(oidc.adminRole());
    }

    public boolean oidcEnabled() {
        return oidc != null && oidc.enabled();
    }

    @Override
    public String toString() {
        return MessageFormat.format("AccessProperties[basicEnabled={0}, oidc={1}]", basicEnabled, oidc);
    }
}
