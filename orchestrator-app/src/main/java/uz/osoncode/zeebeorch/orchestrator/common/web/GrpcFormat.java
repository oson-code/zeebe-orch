package uz.osoncode.zeebeorch.orchestrator.common.web;

import com.google.protobuf.Timestamp;
import io.grpc.stub.StreamObserver;
import jakarta.validation.Validator;
import java.text.MessageFormat;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.api.enums.DesiredState;
import uz.osoncode.zeebeorch.grpc.v1.WorkerProto;
import uz.osoncode.zeebeorch.orchestrator.common.exception.OrchestratorException;

/** Turns the parts of gRPC messages that Protobuf has no type for into ours, and checks messages like HTTP bodies. */
@Component
@RequiredArgsConstructor
public class GrpcFormat {

    private static final TypeReference<Map<String, Object>> OBJECT = new TypeReference<>() {
    };

    private final Validator validator;
    private final JsonMapper json;

    /** @throws OrchestratorException when the request breaks a rule of its type. */
    public <T> T checked(T request) {
        String problems = validator.validate(request).stream().map(problem -> MessageFormat.format("{0} {1}", problem.getPropertyPath(), problem.getMessage())).sorted().collect(Collectors.joining(", "));
        if (!problems.isEmpty()) {
            throw OrchestratorException.invalid(problems);
        }
        return request;
    }

    public UUID uuid(String field, String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            throw OrchestratorException.invalid(MessageFormat.format("{0} is not a UUID", field));
        }
    }

    public Map<String, Object> jsonObject(String field, String text) {
        return read(field, () -> json.readValue(text, OBJECT));
    }

    public Object jsonValue(String field, String text) {
        return read(field, () -> json.readValue(text, Object.class));
    }

    public String jsonText(Object value) {
        return json.writeValueAsString(value);
    }

    public static Timestamp timestamp(Instant instant) {
        return Timestamp.newBuilder().setSeconds(instant.getEpochSecond()).setNanos(instant.getNano()).build();
    }

    public static WorkerProto.DesiredState desiredState(DesiredState state) {
        return switch (state) {
            case RUNNING -> WorkerProto.DesiredState.DESIRED_STATE_RUNNING;
            case DRAINING -> WorkerProto.DesiredState.DESIRED_STATE_DRAINING;
            case STOPPED -> WorkerProto.DesiredState.DESIRED_STATE_STOPPED;
        };
    }

    public static <T> void answer(StreamObserver<T> caller, T message) {
        caller.onNext(message);
        caller.onCompleted();
    }

    private static <T> T read(String field, Supplier<T> reader) {
        try {
            return reader.get();
        } catch (JacksonException e) {
            throw OrchestratorException.invalid(MessageFormat.format("{0} is not valid JSON of the expected form", field));
        }
    }
}
