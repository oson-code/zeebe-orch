package uz.osoncode.zeebeorch.runtime.egress;

import java.net.URI;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import uz.osoncode.zeebeorch.runtime.exception.EgressRefusedException;

/**
 * Which hosts a version may call.
 *
 * @param allowed entries like {@code api.example.com}, {@code *.example.com} or {@code api.example.com:8443}. Without a port, only the usual one is meant.
 */
public record EgressPolicy(List<String> allowed) {

    private static final int HTTP = 80;
    private static final int HTTPS = 443;
    private static final String ANY_SUBDOMAIN = "*.";

    public EgressPolicy {
        allowed = allowed == null ? List.of() : allowed.stream().map(entry -> entry.toLowerCase(Locale.ROOT)).toList();
    }

    /** @throws EgressRefusedException when the address is not allowed. */
    public void check(URI address) {
        boolean secure = "https".equalsIgnoreCase(address.getScheme());
        if (!secure && !"http".equalsIgnoreCase(address.getScheme())) {
            throw new EgressRefusedException("only http and https addresses can be called");
        }
        if (address.getHost() == null || address.getRawUserInfo() != null) {
            throw new EgressRefusedException("the address needs a host and must not contain a user name");
        }
        String host = address.getHost().toLowerCase(Locale.ROOT);
        int port = address.getPort() < 0 ? secure ? HTTPS : HTTP : address.getPort();
        if (allowed.stream().noneMatch(entry -> matches(entry, host, port, secure ? HTTPS : HTTP))) {
            throw new EgressRefusedException(MessageFormat.format("this worker version may not call {0}; add the host to its allowed hosts", port == HTTPS || port == HTTP ? host : MessageFormat.format("{0}:{1}", host, String.valueOf(port))));
        }
    }

    private static boolean matches(String entry, String host, int port, int usualPort) {
        int colon = entry.lastIndexOf(':');
        String name = colon < 0 ? entry : entry.substring(0, colon);
        int wantedPort = colon < 0 ? usualPort : Integer.parseInt(entry.substring(colon + 1));
        boolean sameHost = name.startsWith(ANY_SUBDOMAIN) ? host.endsWith(name.substring(1)) : host.equals(name);
        return sameHost && port == wantedPort;
    }
}
