package uz.osoncode.zeebeorch.routing.model;

import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;

/**
 * How jobs of one type are sent.
 *
 * @param id             the route.
 * @param key            what the route is about.
 * @param headerMatchers BPMN headers a job must carry with exactly these values. Empty matches every job.
 * @param allowFallback  whether the fallback pool may be used.
 * @param targets        the pools.
 * @param version        rises with every change of the route or of a pool it uses.
 */
public record Route(UUID id, RouteKey key, Map<String, String> headerMatchers, boolean allowFallback, List<RouteTarget> targets, long version) {

    /**
     * @throws InvalidRouteException when the weights of a route with weighted targets do not total 10000.
     */
    public Route {
        headerMatchers = Map.copyOf(headerMatchers);
        targets = List.copyOf(targets);
        List<RouteTarget> weighted = targets.stream().filter(target -> target.role().weighted()).toList();
        int total = weighted.stream().mapToInt(RouteTarget::weightBp).sum();
        if (!weighted.isEmpty() && total != RouteTarget.FULL_WEIGHT) {
            throw new InvalidRouteException(MessageFormat.format("weights total {0,number,#}, not 10000", total));
        }
    }

    /** @return the matchers in one canonical text form, equal for equal matchers. */
    public static String matcherKey(Map<String, String> matchers) {
        return new TreeMap<>(matchers).entrySet().stream()
                .map(entry -> MessageFormat.format("{0}={1}", escape(entry.getKey()), escape(entry.getValue())))
                .collect(Collectors.joining("&"));
    }

    /** @return whether the job carries every header this route asks for. */
    public boolean matches(JobFacts job) {
        return key.equals(job.key()) && job.headers().entrySet().containsAll(headerMatchers.entrySet());
    }

    private static String escape(String text) {
        return java.net.URLEncoder.encode(text, java.nio.charset.StandardCharsets.UTF_8);
    }
}
