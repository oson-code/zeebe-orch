package uz.osoncode.zeebeorch.runtime.egress;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.hc.client5.http.DnsResolver;

/**
 * Looks up hosts for UI-authored code and refuses private addresses. The connection goes to exactly the address checked here, so
 * a name cannot change its meaning in between.
 */
@RequiredArgsConstructor
class GuardedDns implements DnsResolver {

    /** Hosts inside the own network that an administrator opened. */
    private final Set<String> openedHosts;

    /** Tells a refusal from a name that does not exist. */
    static final class PrivateAddressException extends UnknownHostException {

        PrivateAddressException(String message) {
            super(message);
        }
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] addresses = InetAddress.getAllByName(host);
        if (!openedHosts.contains(host.toLowerCase(Locale.ROOT)) && !Arrays.stream(addresses).allMatch(PublicAddresses::isPublic)) {
            throw new PrivateAddressException(MessageFormat.format("{0} is inside a private network; an administrator has to open it for the runtime", host));
        }
        return addresses;
    }

    @Override
    public String resolveCanonicalHostname(String host) {
        return host;
    }
}
