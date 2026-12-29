# zeebe-orch for Spring Boot

Turn a method of a Spring bean into a Camunda 8 job worker. The program never talks to Camunda: it takes jobs from a message broker and answers them to a [zeebe-orch](../../README.md) orchestrator.

```xml
<dependency>
    <groupId>uz.osoncode.zeebeorch</groupId>
    <artifactId>zeebe-orch-spring-boot-starter</artifactId>
    <version>${zeebe-orch.version}</version>
</dependency>
```

It needs Java 21 and Spring Boot 4. **There is no release on Maven Central yet.**

```yaml
zeebe-orch:
  url: http://localhost:28080
  token: ${ZEEBE_ORCH_TOKEN}
  brokers:
    redis:
      uri: redis://localhost:6379
```

An administrator creates the token in the UI under Access, and gives it the Worker role. [A complete program](../../examples/spring-boot-worker) is in the examples.

## A worker

```java
@Component
class Payments {

    @ZeebeOrchWorker("charge-card")
    Receipt charge(@Variable int amount, @Variable("customer") String customerId, Job job) throws Exception {
        String receipt = job.once("charge", String.class, () -> bank.charge(customerId, amount, job.idempotencyKey()));
        return new Receipt(receipt);
    }
}
```

Without a name in the annotation, the job type is the name of the method. `concurrency` sets how many jobs run at once (8 by default).

**A method that can't work stops the program at the start,** with the reason. No job is taken first.

## What a method can take

| Parameter | Gets |
|---|---|
| `@Variable` | One process variable, converted to the parameter's type. `optional = false` fails the job when it is missing |
| `@VariablesAsType` | All variables as one object |
| `@CustomHeaders` | The headers of the BPMN element, as `Map<String, String>` |
| `@JobKey`, `@ProcessInstanceKey`, `@RootProcessInstanceKey`, `@ElementInstanceKey`, `@ProcessDefinitionKey` | A key, as `long`, `Long` or `String` |
| `Job` | Everything about the job, with `once(…)`, `idempotencyKey()` and `cancelled()` |
| `JobDetails`, `JobEnvelope` | The job's data |
| `CamundaApi` | Camunda's REST API through the orchestrator, within the rights of the token |

## What a method can return or throw

| The method | What happens |
|---|---|
| returns an object, a map, or a text or stream with a JSON object | Its properties become process variables |
| returns nothing or `null` | The job is completed without variables |
| returns an `Answer` | That answer: complete, fail, BPMN error, deny or correct a user task, choose ad-hoc steps |
| throws `BpmnError` | An error event in the process catches it |
| throws `OutcomeUnknownException` | The job is held until a person decides |
| throws anything else | The job runs again, or becomes an incident when no retries are left |

If the work is done but the result can't be turned into variables, the job is held as well. Failing it would repeat the work.

## Answering later

With `autoComplete = false`, the job stays open after the method returns, until something answers it. That may be another thread:

```java
@ZeebeOrchWorker(type = "print-label", autoComplete = false)
void print(@Variable String address, Job job) {
    printer.print(address).whenComplete((label, problem) ->
            job.answer(problem == null ? Answer.complete(Map.of("label", label)) : Answer.fail(problem.getMessage())));
}
```

The job stays reserved meanwhile. Every path has to answer it: a job that is never answered stays open until the program ends, and is held then.

## Moving from Camunda's `@JobWorker`

Change the annotation, and most methods work as they are:

```java
import io.camunda.client.annotation.Variable;             // Camunda's annotations are understood
import io.camunda.client.api.response.ActivatedJob;       // and so are its types
import io.camunda.client.exception.CamundaError;

@ZeebeOrchWorker(type = "charge-card")                    // was: @JobWorker(type = "charge-card")
Receipt charge(@Variable int amount, ActivatedJob job) {
    if (amount <= 0) {
        throw CamundaError.bpmnError("INVALID_AMOUNT", "nothing to charge");
    }
    …
}
```

Keep Camunda's library on the class path for this. It is only used for its types:

| From | Works |
|---|---|
| `camunda-client-java` | `ActivatedJob`, `UserTaskProperties`, `JobClient`, `CamundaClient` |
| `camunda-spring-boot-starter` | The parameter annotations, `@Document` with `DocumentReferenceResponse`, a list of them or `DocumentContext`, new documents in the result, `CamundaError.bpmnError` and `jobError`, `UserTaskResultFunction`, `AdHocSubProcessResultFunction` |

The annotations in `uz.osoncode.zeebeorch.spring` have the same names, so later you only change the imports and drop Camunda's library.

Camunda's own starter can run in the same program while you move one worker after the other. Methods with `@JobWorker` keep talking to Camunda directly, without the protection from repeated runs.

**What is different:**

- **`JobClient` answers only the job at hand,** with its complete, fail and error commands. They go to the orchestrator, from any thread, and the first one counts. Fetching other jobs with it isn't possible.
- **`CamundaClient` reaches Camunda through the orchestrator,** within the rights of the token. Everything but the commands for its own job needs a further role, in most cases Operator.
- **`timeout` and `fetchVariables` belong to the route,** where an administrator sets them. The timeout no longer limits how long the work may take. `maxJobsActive` is now `concurrency`.
- **`getJobLeaseToken()` is null and `getWorker()` is `zeebe-orch`,** because the orchestrator holds the job in Zeebe.
- **Reading or returning documents needs the Operator role** beside the Worker role, because documents are process data.
- **A `DocumentContext` is returned in a map or as a field of the result,** so that its variable has a name. If the upload fails, the job is held, because the work is done already.
