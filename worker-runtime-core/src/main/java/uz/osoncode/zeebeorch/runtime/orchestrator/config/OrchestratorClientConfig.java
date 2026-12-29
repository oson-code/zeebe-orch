package uz.osoncode.zeebeorch.runtime.orchestrator.config;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import uz.osoncode.zeebeorch.runtime.config.RuntimeProperties;

/** The connection to the orchestrator's runtime API. */
@Configuration
public class OrchestratorClientConfig {

    public static final String ORCHESTRATOR_CLIENT = "orchestratorRestClient";

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    /** Programs can be large. */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);

    @Bean(ORCHESTRATOR_CLIENT)
    public RestClient orchestratorRestClient(RestClient.Builder builder, RuntimeProperties properties) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(READ_TIMEOUT);
        return builder.baseUrl(properties.url()).requestFactory(requests).defaultHeaders(headers -> {
            headers.setBearerAuth(properties.token());
            headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        }).build();
    }
}
