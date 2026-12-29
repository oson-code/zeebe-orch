package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.response.DocumentReferenceResponse;
import io.camunda.client.exception.BpmnError;
import io.camunda.client.exception.JobError;
import io.camunda.client.jobhandling.DocumentContext;
import io.camunda.client.jobhandling.result.AdHocSubProcessResultFunction;
import io.camunda.client.jobhandling.result.UserTaskResultFunction;
import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.annotation.MergedAnnotations;
import uz.osoncode.zeebeorch.api.answer.BusinessError;
import uz.osoncode.zeebeorch.api.answer.Completion;
import uz.osoncode.zeebeorch.api.answer.Failure;
import uz.osoncode.zeebeorch.client.Answer;
import uz.osoncode.zeebeorch.client.Job;

/** The errors, documents and result functions of Camunda's Spring Boot starter in worker methods. */
final class CamundaStarterSupport implements MethodSupport {

    private static final String DOCUMENT = MessageFormat.format("{0}.Document", AnnotatedArguments.CAMUNDA);
    /** What a document parameter gets, by its type. */
    private static final Map<Class<?>, BiFunction<Job, List<DocumentReferenceResponse>, Object>> DOCUMENTS = Map.of(
            DocumentReferenceResponse.class, (job, references) -> references.isEmpty() ? null : references.getFirst(),
            List.class, (job, references) -> references,
            DocumentContext.class, CamundaDocuments::of);

    private final Values values;
    private final CamundaNewDocuments newDocuments;
    private final Map<Class<?>, Function<Object, Answer>> results;
    private final Map<Class<?>, BiFunction<Exception, Job, Answer>> errors;

    CamundaStarterSupport(Values values, CamundaGateway gateway) {
        this.values = values;
        newDocuments = new CamundaNewDocuments(gateway::client, values);
        results = Map.of(
                UserTaskResultFunction.class, result -> taskResult((UserTaskResultFunction) result),
                AdHocSubProcessResultFunction.class, result -> adHocResult((AdHocSubProcessResultFunction) result));
        errors = Map.of(BpmnError.class, (error, job) -> businessError((BpmnError) error), JobError.class, (error, job) -> failure((JobError) error, job));
    }

    @Override
    public void check(Method method) {
        if (DocumentContext.class.isAssignableFrom(method.getReturnType())) {
            throw new IllegalStateException(MessageFormat.format("{0} returns a DocumentContext without a name for its variable. Return it in a map or as a field of an object", method));
        }
    }

    @Override
    public Optional<Function<Job, Object>> argument(MethodParameter parameter) {
        MergedAnnotation<?> annotation = MergedAnnotations.from(parameter.getParameter()).get(DOCUMENT);
        if (!annotation.isPresent()) {
            return Optional.empty();
        }
        return Optional.ofNullable(DOCUMENTS.get(parameter.getParameterType())).map(value -> documents(AnnotatedArguments.name(parameter, annotation), annotation.getBoolean("optional"), value));
    }

    private Function<Job, Object> documents(String name, boolean optional, BiFunction<Job, List<DocumentReferenceResponse>, Object> value) {
        return job -> {
            List<DocumentReferenceResponse> references = job.variables().containsKey(name) ? new CamundaJob(job, values).getDocumentReferences(name) : List.of();
            if (references.isEmpty() && !optional) {
                throw new IllegalArgumentException(MessageFormat.format("the variable ''{0}'' holds no document", name));
            }
            return value.apply(job, references);
        };
    }

    @Override
    public Optional<Answer> answer(Object result) {
        return results.entrySet().stream().filter(entry -> entry.getKey().isInstance(result)).findFirst().map(entry -> entry.getValue().apply(result))
                .or(() -> CamundaNewDocuments.in(result).isEmpty() ? Optional.empty() : Optional.of(Answer.complete(newDocuments.variables(result))));
    }

    @Override
    public Optional<Answer> answer(Exception error, Job job) {
        return errors.entrySet().stream().filter(entry -> entry.getKey().isInstance(error)).findFirst().map(entry -> entry.getValue().apply(error, job));
    }

    private Answer taskResult(UserTaskResultFunction function) {
        CamundaTaskResult result = new CamundaTaskResult();
        function.apply(result);
        return Answer.complete(new Completion(null, null, result.result(), null));
    }

    private Answer adHocResult(AdHocSubProcessResultFunction function) {
        CamundaAdHocResult result = new CamundaAdHocResult(values);
        function.apply(result);
        return Answer.complete(new Completion(variables(function.getVariables()), null, null, result.result()));
    }

    private Answer businessError(BpmnError error) {
        return Answer.error(new BusinessError(error.getErrorCode(), error.getErrorMessage(), variables(error.getVariables())));
    }

    private Answer failure(JobError error, Job job) {
        int retries = error.getRetries() == null ? Math.max(0, job.details().retries() - 1) : error.getRetries();
        Duration pause = error.getRetryBackoff() == null ? null : error.getRetryBackoff().apply(retries);
        return Answer.fail(new Failure(error.getRetries(), pause == null ? null : pause.toMillis(), error.getErrorMessage(), variables(error.getVariables())));
    }

    private Map<String, Object> variables(Object found) {
        return found == null ? null : values.properties(found);
    }
}
