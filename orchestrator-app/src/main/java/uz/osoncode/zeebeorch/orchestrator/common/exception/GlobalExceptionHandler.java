package uz.osoncode.zeebeorch.orchestrator.common.exception;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.text.MessageFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import uz.osoncode.zeebeorch.api.enums.ErrorCode;
import uz.osoncode.zeebeorch.api.error.ApiError;
import uz.osoncode.zeebeorch.ledger.exception.HoldDecisionException;
import uz.osoncode.zeebeorch.orchestrator.integration.camunda.exception.CamundaUnavailableException;
import uz.osoncode.zeebeorch.routing.exception.IllegalTransitionException;
import uz.osoncode.zeebeorch.routing.exception.InvalidRouteException;
import uz.osoncode.zeebeorch.transport.exception.TransportException;

/** Turns every failure into an {@link ApiError}. Unknown faults are logged and never described to the caller. */
@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private final Tracer tracer;

    @ExceptionHandler(OrchestratorException.class)
    ResponseEntity<Object> refused(OrchestratorException failure) {
        return answer(ErrorStatus.of(failure.getCode()), failure.getCode(), failure.getMessage(), Map.of());
    }

    @ExceptionHandler({InvalidRouteException.class, IllegalTransitionException.class, HoldDecisionException.class})
    ResponseEntity<Object> ruleBroken(RuntimeException failure) {
        return answer(HttpStatus.CONFLICT, ErrorCode.CONFLICT, failure.getMessage(), Map.of());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<Object> duplicate(DuplicateKeyException failure) {
        return answer(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "it already exists", Map.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> unstorable(DataIntegrityViolationException failure) {
        return UnstorableValue.caused(failure) ? answer(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, UnstorableValue.MESSAGE, Map.of()) : unexpected(failure);
    }

    @ExceptionHandler(TransportException.class)
    ResponseEntity<Object> brokerFailed(TransportException failure) {
        log.warn("a broker call failed", failure);
        return answer(HttpStatus.BAD_GATEWAY, ErrorCode.UPSTREAM_UNAVAILABLE, failure.getMessage(), Map.of());
    }

    @ExceptionHandler(CamundaUnavailableException.class)
    ResponseEntity<Object> camundaFailed(CamundaUnavailableException failure) {
        log.warn("a call to Camunda failed", failure);
        return answer(HttpStatus.BAD_GATEWAY, failure.isNeverSent() ? ErrorCode.UPSTREAM_UNAVAILABLE : ErrorCode.OUTCOME_UNKNOWN, failure.getMessage(), Map.of());
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Object> unauthenticated(AuthenticationException failure) {
        return answer(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, failure.getMessage(), Map.of());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> denied(AccessDeniedException failure) {
        return answer(HttpStatus.FORBIDDEN, ErrorCode.DENY_GRANT, "not allowed", Map.of());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception failure) {
        log.error("a request failed", failure);
        return answer(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL, "something went wrong here", Map.of());
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException failure, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> fields = new TreeMap<>();
        failure.getBindingResult().getFieldErrors().forEach(error -> fields.put(error.getField(), error.getDefaultMessage()));
        return answer(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "some fields are missing or wrong", fields);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException failure, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> fields = failure.getCause() instanceof DatabindException problem ? Map.of(pathOf(problem), reasonOf(problem)) : Map.of();
        return answer(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, fields.isEmpty() ? "the body is not valid JSON" : "some fields are missing or wrong", fields);
    }

    private static String reasonOf(DatabindException problem) {
        return problem instanceof UnrecognizedPropertyException ? "is unknown" : "is missing or has the wrong type";
    }

    /** @return the field as a caller writes it, such as {@code jobTypes[0].jobType}. */
    private static String pathOf(DatabindException problem) {
        String path = problem.getPath().stream().map(step -> step.getPropertyName() == null ? MessageFormat.format("[{0}]", step.getIndex()) : MessageFormat.format(".{0}", step.getPropertyName()))
                .collect(Collectors.joining());
        return path.startsWith(".") ? path.substring(1) : path;
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception failure, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ErrorCode code = status.value() == HttpStatus.NOT_FOUND.value() ? ErrorCode.NOT_FOUND : ErrorCode.INVALID_REQUEST;
        String message = failure instanceof ErrorResponse response ? response.getBody().getDetail() : "the request is malformed";
        return answer(status, code, message, Map.of());
    }

    private ResponseEntity<Object> answer(HttpStatusCode status, ErrorCode code, String message, Map<String, String> fields) {
        Span span = tracer.currentSpan();
        return ResponseEntity.status(status).body(new ApiError(code, message, span == null ? null : span.context().traceId(), fields));
    }
}
