package uz.osoncode.zeebeorch.runtime.egress;

import java.util.Map;

/** An answer from the outside. */
public record EgressResponse(int status, Map<String, String> headers, String body) {
}
