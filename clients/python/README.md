# zeebe-orch for Python

Write Camunda 8 job workers in Python. The program needs no Zeebe client and never talks to Camunda: it takes jobs from a message broker and answers them over HTTP to a [zeebe-orch](../../README.md) orchestrator.

The package is not on PyPI yet. Install it from this folder, with the extra of the broker that you use (`redis`, `kafka`, `rabbitmq` or `activemq`):

```bash
pip install "./clients/python[redis]"
```

It needs Python 3.11 or newer.

## A worker

```python
import os

from zeebe_orch import Answer, BpmnError, Job, ZeebeOrch, complete

orchestrator = ZeebeOrch(
    "http://localhost:28080",
    os.environ["WORKER_TOKEN"],
    {"redis": "redis://localhost:6379"},
    name="payments",
)


@orchestrator.worker("charge-card", concurrency=4)
def charge(job: Job) -> Answer:
    if job.variables["amount"] <= 0:
        raise BpmnError("INVALID_AMOUNT")
    receipt = job.once("charge", lambda: bank.charge(job.variables["amount"], key=job.idempotency_key))
    return complete({"receipt": receipt})


orchestrator.run()
```

`bank` stands for your own code. `run()` works until the program is asked to stop (SIGTERM or Ctrl+C) and lets the current jobs finish first. An administrator creates the token in the UI under Access, and gives it the Worker role.

## Answers

| The handler | What happens |
|---|---|
| returns `complete({...})` | The variables go to the process |
| returns nothing | The job is completed without variables |
| returns `fail("...", retries=…, backoff_seconds=…)` | The job runs again, or becomes an incident when no retries are left |
| raises any other exception | The same, with one retry less |
| raises `BpmnError("CODE")` or returns `error("CODE")` | An error event in the process catches it |
| raises `OutcomeUnknownError("...")` | The job is held until a person decides |
| returns `deny("...")` or `correct(assignee=…)` | For user task listeners |
| returns `activate({"element": {...}})` | For ad-hoc sub-processes |

If the handler returns something that can't be sent as an answer, the job is held too. The work is done by then, and failing it would repeat the work.

## Work that must happen once

- **Don't fail a job after a call without an answer.** If a payment call times out, nobody knows whether the money moved. Raise `OutcomeUnknownError`, and the job waits for a person instead of being repeated.
- **Use `job.once(name, step)` for each outside effect.** Its result is stored. When the job runs again, a finished step is not repeated. If the step certainly had no effect, raise `StepNotDoneError` in it, and it may run again.
- **Pass on `job.idempotency_key`.** It is the same for every run of a job, so a payment provider can recognise a repeat.

A worker that dies in the middle of a job does not cause a second run either. The job is held, unless its job type is marked safe to repeat.

## Long jobs and cancelled processes

A job may take hours, because the client keeps its lease alive. Python can't interrupt a handler, so long work should ask from time to time whether it still matters:

```python
while not finished():
    if job.wait_cancelled(5):
        return None
```

## Camunda's API

`job.camunda` and `orchestrator.camunda()` reach Camunda's own REST API through the orchestrator. The token needs the permission for it, and Camunda's documentation applies unchanged. Commands take an idempotency key, so repeating one does not start a second process:

```python
orchestrator.camunda().command("POST", "/process-instances", {"processDefinitionId": "order"}, idempotency_key="order-17")
```

## Traces

With the `otel` extra and an OpenTelemetry SDK set up in the program, each job continues the trace of its dispatch. Without them nothing changes.

## Working on the client

```bash
pip install --group dev -e ".[redis,kafka,rabbitmq,activemq,otel]"
ruff check . && ruff format --check . && mypy && pytest
```

The [conformance suite](../../docs/conformance.md) checks the client against a real orchestrator, Camunda and all four brokers.
