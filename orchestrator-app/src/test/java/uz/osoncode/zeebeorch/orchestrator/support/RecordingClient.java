package uz.osoncode.zeebeorch.orchestrator.support;

import io.camunda.client.CamundaClient;
import io.camunda.client.CredentialsProvider;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.text.MessageFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListSet;

/** Camunda's own Java client, pointed at the orchestrator. Notes which of its methods were used. */
public final class RecordingClient implements InvocationHandler, AutoCloseable {

    private final CamundaClient real;
    private final Set<String> used = new ConcurrentSkipListSet<>();

    public RecordingClient(URI address, String token) {
        real = CamundaClient.newClientBuilder().applyEnvironmentVariableOverrides(false).restAddress(address).preferRestOverGrpc(true).credentialsProvider(new BearerToken(token)).build();
    }

    /** Signs in to the orchestrator, not to Camunda. */
    private record BearerToken(String token) implements CredentialsProvider {

        @Override
        public void applyCredentials(CredentialsApplier request) {
            request.put("Authorization", MessageFormat.format("Bearer {0}", token));
        }

        @Override
        public boolean shouldRetryRequest(StatusCode status) {
            return false;
        }
    }

    public CamundaClient recorded() {
        return (CamundaClient) Proxy.newProxyInstance(CamundaClient.class.getClassLoader(), new Class<?>[]{CamundaClient.class}, this);
    }

    public CamundaClient unrecorded() {
        return real;
    }

    public Set<String> used() {
        return used;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
        used.add(method.getName());
        try {
            return method.invoke(real, arguments);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    @Override
    public void close() {
        real.close();
    }
}
