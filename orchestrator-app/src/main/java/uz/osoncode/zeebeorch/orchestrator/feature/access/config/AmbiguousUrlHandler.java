package uz.osoncode.zeebeorch.orchestrator.feature.access.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.api.error.ApiError;

/** Answers in our own form when a URL is refused before it reaches a controller. */
@Component
@RequiredArgsConstructor
class AmbiguousUrlHandler implements RequestRejectedHandler {

    private final JsonMapper json;

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, RequestRejectedException failure) throws IOException {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(new ApiError(ErrorCode.INVALID_REQUEST, "the URL is ambiguous", null, Map.of())));
    }
}
