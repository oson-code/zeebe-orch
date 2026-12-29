package uz.osoncode.zeebeorch.zeebe.connection;

import io.camunda.client.CamundaClient;
import io.camunda.client.CredentialsProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.text.MessageFormat;
import java.util.Map;
import java.util.TreeMap;
import uz.osoncode.zeebeorch.zeebe.job.ZeebeJobs;

/** An open connection to one Camunda environment. Other modules use this instead of the Camunda client. */
public final class CamundaConnection implements AutoCloseable {

    private final CamundaEnvironment environment;
    private final CamundaClient client;
    private final ZeebeJobs jobs;

    public CamundaConnection(CamundaEnvironment environment) {
        this.environment = environment;
        this.client = CamundaClients.create(environment);
        this.jobs = new ZeebeJobs(environment, client);
    }

    /** @return the job commands. */
    public ZeebeJobs jobs() {
        return jobs;
    }

    @Override
    public void close() {
        client.close();
    }

    /** Signs plain HTTP requests in to Camunda. OIDC tokens are fetched once and renewed when they expire. */
    public static final class Login {

        private final CredentialsProvider credentials;

        public Login(CamundaEnvironment environment) {
            this.credentials = CamundaClients.credentials(environment);
        }

        /** @return the headers to add to a request. */
        public Map<String, String> headers() {
            Map<String, String> headers = new TreeMap<>();
            if (credentials != null) {
                try {
                    credentials.applyCredentials(headers::put);
                } catch (IOException e) {
                    throw new UncheckedIOException("could not sign in to Camunda", e);
                }
            }
            return headers;
        }
    }

    /** @return the base address of the REST API, with the path of the physical tenant if there is one. */
    public static URI restBase(CamundaEnvironment environment) {
        URI root = clusterBase(environment);
        return environment.physicalTenantId() == null ? root : URI.create(MessageFormat.format("{0}/physical-tenants/{1}", root, environment.physicalTenantId()));
    }

    /** @return the address of the cluster itself, whichever physical tenant the environment is. */
    public static URI clusterBase(CamundaEnvironment environment) {
        return URI.create(environment.restAddress().toString().replaceAll("/+$", ""));
    }
}
