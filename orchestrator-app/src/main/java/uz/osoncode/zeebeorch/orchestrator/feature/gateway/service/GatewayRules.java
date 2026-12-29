package uz.osoncode.zeebeorch.orchestrator.feature.gateway.service;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.web.util.UriUtils;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;
import uz.osoncode.zeebeorch.orchestrator.feature.access.api.enums.Role;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.CamundaApiRoot;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.enums.GatewayArea;

/** What a caller needs for a call of Camunda's REST API. */
public final class GatewayRules {

    // no empty, "." or ".." segments, path parameters, backslashes, control characters or second layer of encoding
    private static final Pattern CLEAR_PATH = Pattern.compile("(/(?!\\.{1,2}(/|$))[^/;\\\\%\\p{Cntrl}]+)+");
    private static final Pattern NOT_A_PATH = Pattern.compile("[?#]");
    private static final Pattern READ_BY_POST = Pattern.compile("/(.+/)?search|/.*statistics(/.*)?");
    private static final Pattern PROCESS_DATA = Pattern.compile("/(variables|documents|decision-instances|cluster-variables|message-subscriptions|correlated-message-subscriptions)(/.*)?|/.*/variables.*|/.*/effective-variables.*");
    // unknown calls below a job are refused too, so a new Camunda version cannot open a way around the lease API
    private static final Pattern SETTLES_JOBS = Pattern.compile("/jobs/(?!search$|statistics/|batch-update$)[^/]+(/.+)?");
    private static final Pattern CLUSTER_STATUS = Pattern.compile("/status(/.*)?");
    private static final Pattern JOB_UPDATE = Pattern.compile("/jobs/\\d+");
    private static final Map<GatewayArea, Pattern> AREAS = Map.of(
            GatewayArea.SECRETS, Pattern.compile("/secrets(/.*)?"),
            GatewayArea.CLOCK, Pattern.compile("/clock(/.*)?"),
            GatewayArea.RECOVERY, Pattern.compile("/(cluster|recovery|backups|system/recovery)(/.*)?"),
            GatewayArea.IDENTITY, Pattern.compile("/(users|groups|roles|tenants|mapping-rules|authorizations|setup)(/.*)?"));

    private GatewayRules() {
    }

    /** Reads a path the way Camunda does. Paths that two servers could read differently are refused. */
    private static String readPath(String rawPath) {
        String path;
        try {
            path = UriUtils.decode(rawPath, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw OrchestratorException.invalid("the path is not encoded correctly");
        }
        boolean hidesSlash = path.chars().filter(c -> c == '/').count() != rawPath.chars().filter(c -> c == '/').count();
        if (hidesSlash || NOT_A_PATH.matcher(rawPath).find() || !CLEAR_PATH.matcher(path).matches()) {
            throw OrchestratorException.invalid("the path is ambiguous");
        }
        return path;
    }

    /**
     * What a call needs.
     *
     * @param role    the role.
     * @param area    the sensitive area it touches, or null.
     * @param command whether it may change something.
     */
    public record Need(Role role, GatewayArea area, boolean command) {
    }

    /**
     * @param api     which of Camunda's APIs is called.
     * @param rawPath the path within it as it was sent, without the query.
     * @throws OrchestratorException when the call is never allowed here.
     */
    public static Need check(CamundaApiRoot api, String method, String rawPath) {
        String path = readPath(rawPath);
        return api == CamundaApiRoot.CLUSTER ? checkCluster(method, path) : checkEngine(method, path);
    }

    /** Everyone may ask whether the cluster is healthy. The rest can stop or restore it. */
    private static Need checkCluster(String method, String path) {
        boolean read = "GET".equals(method);
        return read && CLUSTER_STATUS.matcher(path).matches() ? new Need(Role.VIEWER, null, false) : new Need(Role.ADMIN, GatewayArea.RECOVERY, !read);
    }

    private static Need checkEngine(String method, String path) {
        if (SETTLES_JOBS.matcher(path).matches() && !("PATCH".equals(method) && JOB_UPDATE.matcher(path).matches())) {
            throw new OrchestratorException(ErrorCode.DENY_GRANT, "jobs are fetched and answered only through the lease API, which keeps them from running twice");
        }
        boolean read = "GET".equals(method) || ("POST".equals(method) && READ_BY_POST.matcher(path).matches());
        GatewayArea area = AREAS.entrySet().stream().filter(entry -> entry.getValue().matcher(path).matches()).map(Map.Entry::getKey).findFirst().orElse(null);
        // looking at users and roles is ordinary reading, changing them is not
        if (area != null && !(area == GatewayArea.IDENTITY && read)) {
            return new Need(Role.ADMIN, area, !read);
        }
        return new Need(read && !PROCESS_DATA.matcher(path).matches() ? Role.VIEWER : Role.OPERATOR, null, !read);
    }
}
