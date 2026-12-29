# zeebe-orch for Java

Write Camunda 8 job workers in Java. The program needs no Zeebe client and never talks to Camunda: it takes jobs from a message broker and answers them to a [zeebe-orch](../../README.md) orchestrator.

With Spring Boot, use [the starter](../spring-boot-starter/README.md) instead. It turns annotated methods into workers.

```xml
<dependency>
    <groupId>uz.osoncode.zeebeorch</groupId>
    <artifactId>zeebe-orch-client</artifactId>
    <version>${zeebe-orch.version}</version>
</dependency>
```

It needs Java 21. Redis works at once; for another broker, add `zeebe-orch-transport-kafka`, `-rabbitmq` or `-activemq` of the same version. **There is no release on Maven Central yet.**

## A worker

```java
ZeebeOrch orch = ZeebeOrch.builder()
        .url("http://localhost:28080")
        .token(System.getenv("ZEEBE_ORCH_TOKEN"))
        .broker("redis", "redis://localhost:6379")
        .build();
Runtime.getRuntime().addShutdownHook(new Thread(orch::close));

orch.worker("charge-card").concurrency(4).handler(job -> {
    long amount = job.variable("amount", Long.class);
    String receipt = job.once("charge", String.class, () -> bank.charge(amount, job.idempotencyKey()));
    return Answer.complete(Map.of("receipt", receipt));
}).open();
```

`bank` stands for your own code. `close()` takes no new jobs and lets the current ones finish. An administrator creates the token in the UI under Access, and gives it the Worker role. [A complete program](../../examples/java-worker) is in the examples.

## Answers

| The handler | What happens |
|---|---|
| returns `Answer.complete(variables)` | The variables go to the process |
| returns `null` | The job is completed without variables |
| returns `Answer.later()` | Another thread answers with `job.answer(…)` |
| returns `Answer.fail(…)` | The job runs again, or becomes an incident when no retries are left |
| throws `BpmnError` | An error event in the process catches it |
| throws `OutcomeUnknownException` | The job is held until a person decides |
| throws any other exception | Like `fail`, with one retry less |

If the work is done but the result can't be sent, or an `Error` such as a missing class stops the handler, the job is held too. Failing it could repeat the work.

`Answer` also has the answers for user task listeners and ad-hoc sub-processes.

## Work that must happen once

- **Don't fail a job after a call without an answer.** If a payment call times out, nobody knows whether the money moved. Throw `OutcomeUnknownException`, and the job waits for a person instead of being repeated.
- **Use `job.once(name, type, step)` for each outside effect.** Its result is stored, and a later run skips the step. If it certainly had no effect, throw `StepNotDoneException` in it, and it may run again.
- **Pass on `job.idempotencyKey()`.** It is the same for every run of a job.

## More

- **Long jobs** may take hours, because the client keeps them reserved. Ask `job.cancelled()` from time to time whether the work still matters.
- **Work in other threads:** return `Answer.later()`, and call `job.answer(…)` when the work is done. The client keeps the job reserved until then. If the program dies before, the job is held like any other. Nobody interrupts your thread when the process is cancelled, so ask `job.cancelled()`.
- **A new version beside the old one:** `.canary("redis", "charge-card-v2")`. It gets no jobs until someone gives it a share under Routes.
- **Only some jobs:** `.onlyWithHeaders(Map.of("region", "eu"))` takes those with this header in the process.
- **Copies for testing:** `.shadowHandler(…)` gets copies of jobs that others work on. Its answers go nowhere.
- **Camunda's API:** `job.camunda()` and `orch.camunda(…)` reach it through the orchestrator, within the rights of the token.
- **Traces:** with OpenTelemetry in the program, each job continues the trace of its dispatch.
