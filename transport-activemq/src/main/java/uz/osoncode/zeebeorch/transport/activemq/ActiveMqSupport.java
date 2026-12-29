package uz.osoncode.zeebeorch.transport.activemq;

import jakarta.jms.JMSException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.regex.Pattern;
import org.apache.activemq.ActiveMQConnection;
import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.activemq.RedeliveryPolicy;
import uz.osoncode.zeebeorch.transport.adapter.TransportSettings;

/** Connection setup. The user and password come from the address, as in {@code tcp://user:password@host:61616}, or from the options {@code username} and {@code password}. */
final class ActiveMqSupport {

    private static final int TIMEOUT_MILLIS = 10_000;

    private ActiveMqSupport() {
    }

    static ActiveMQConnection connect(TransportSettings settings) throws JMSException {
        String[] credentials = credentials(settings.uri());
        ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory(withoutCredentials(settings.uri()));
        factory.setUserName(settings.option("username", credentials[0]));
        factory.setPassword(settings.option("password", credentials[1]));
        factory.setConnectResponseTimeout(TIMEOUT_MILLIS);
        factory.setSendTimeout(TIMEOUT_MILLIS);
        // no prefetch: a message waits in the broker for a free worker, not behind a busy one
        factory.getPrefetchPolicy().setQueuePrefetch(0);
        factory.setRedeliveryPolicy(redelivery());
        ActiveMQConnection connection = (ActiveMQConnection) factory.createConnection();
        try {
            connection.start();
        } catch (JMSException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    private static String[] credentials(String uri) {
        String[] parts = inAddress(uri).split(":", 2);
        return parts.length < 2 ? new String[2] : new String[] {decode(parts[0]), decode(parts[1])};
    }

    private static String withoutCredentials(String uri) {
        String credentials = inAddress(uri);
        return credentials.isEmpty() ? uri : uri.replaceFirst(Pattern.quote(MessageFormat.format("{0}@", credentials)), "");
    }

    /** A list of brokers, such as {@code failover:(tcp://a:61616,tcp://b:61616)}, has no place for them. */
    private static String inAddress(String uri) {
        String authority = URI.create(uri).getRawAuthority();
        return authority == null || !authority.contains("@") ? "" : authority.substring(0, authority.lastIndexOf('@'));
    }

    private static String decode(String text) {
        return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    /** Never gives up on a message: the orchestrator expires jobs, not the broker. */
    private static RedeliveryPolicy redelivery() {
        RedeliveryPolicy policy = new RedeliveryPolicy();
        policy.setMaximumRedeliveries(RedeliveryPolicy.NO_MAXIMUM_REDELIVERIES);
        policy.setInitialRedeliveryDelay(1000);
        policy.setRedeliveryDelay(1000);
        return policy;
    }
}
