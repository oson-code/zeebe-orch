package uz.osoncode.zeebeorch.api.error;

import java.util.Map;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;

/**
 * Every refused call answers with this.
 *
 * @param code    why, for programs.
 * @param message why, for people.
 * @param traceId finds the call in the traces and logs, or null.
 * @param fields  problems per request field; empty unless the request is malformed.
 */
public record ApiError(ErrorCode code, String message, String traceId, Map<String, String> fields) {
}
