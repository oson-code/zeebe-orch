package uz.osoncode.zeebeorch.runtime.egress;

import java.time.Duration;
import java.util.Set;

/**
 * Limits for calls to the outside.
 *
 * @param openedHosts hosts with private addresses that may be called anyway.
 */
public record EgressSettings(Set<String> openedHosts, Duration connectTimeout, Duration timeout, Duration maxTimeout, int maxAnswerBytes, int maxConnections) {
}
