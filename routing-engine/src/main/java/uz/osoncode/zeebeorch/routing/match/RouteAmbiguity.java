package uz.osoncode.zeebeorch.routing.match;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import uz.osoncode.zeebeorch.routing.model.Route;

/** Finds routes that could tie for a job, so they are refused when written instead of resolved at random. */
public final class RouteAmbiguity {

    private RouteAmbiguity() {
    }

    /**
     * Two routes tie when they ask for the same number of headers and some job could carry both sets.
     *
     * @param candidate the route about to be saved.
     * @param existing  the saved routes.
     * @return a route the candidate would tie with.
     */
    public static Optional<Route> findTie(Route candidate, Collection<Route> existing) {
        return existing.stream()
                .filter(other -> !other.id().equals(candidate.id()) && other.key().equals(candidate.key()))
                .filter(other -> other.headerMatchers().size() == candidate.headerMatchers().size())
                .filter(other -> compatible(other.headerMatchers(), candidate.headerMatchers()))
                .findFirst();
    }

    private static boolean compatible(Map<String, String> left, Map<String, String> right) {
        return left.entrySet().stream().allMatch(entry -> right.getOrDefault(entry.getKey(), entry.getValue()).equals(entry.getValue()));
    }
}
