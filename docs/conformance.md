# Testing a client

The conformance suite checks a worker client from the outside. It starts your worker program next to a real Camunda, a real orchestrator and a real broker, and then does what production does sooner or later: it delivers messages twice, cancels processes, stops the orchestrator and kills the program.

The Java and Python clients of this project pass the same checks.

## Test your own client

1. Write a small worker program with your client, as described below, and build an image of it.
2. Run the suite with the name of the image:

```bash
scripts/mvn --docker verify -pl e2e-tests -am -Dit.test=OtherClientIT -Dconformance.image=my-client-test -Dconformance.broker=redis \
  -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false
```

`conformance.broker` is `redis`, `kafka`, `rabbitmq` or `activemq`. A client only has to pass for the brokers that it supports.

The container runs in the host's network. Each check prints one line when it is done, and the last lines of your program's output when it fails.

## The worker program

It registers for one job type, works on at least two jobs at the same time, and stops properly on SIGTERM. Its settings are environment variables:

| Variable | Meaning |
|---|---|
| `ORCHESTRATOR_URL` | The address of the orchestrator |
| `ORCHESTRATOR_TOKEN` | The token of the program |
| `BROKER` | `redis`, `kafka`, `rabbitmq` or `activemq` |
| `BROKER_URI` | The address of the broker |
| `BROKER_STOMP_URI` | ActiveMQ only: its address for STOMP |
| `JOB_TYPE` | The job type to work on |
| `SERVICE_URL` | A test service that stands for the world outside |

Every job has the variables `case` and `name`. `case` says what the handler does:

| Case | The handler |
|---|---|
| `echo` | completes with `echo` (the variable `value`, unchanged), `key` (the idempotency key) and `region` (the custom header `region`) |
| `nothing` | completes without variables |
| `fail` | fails with the message `failed on purpose` and no retries |
| `error` | answers with the BPMN error `E1` |
| `bug` | throws an unexpected exception with the message `broken on purpose` |
| `work` | reports `started`, asks for `released` every 100 ms until it is `true`, and then completes. If the job is cancelled meanwhile, it reports `cancelled` and stops |
| `once` | reports `charges` in a run-once step called `charge`. In the first run it then fails with one retry left. In later runs it completes with `receipt`, the result of the step |
| `unknown` | reports `charges`, and then says that the outcome is unknown, with the reason `no answer from the bank` |

The test service has four addresses. `{name}` is the variable `name` of the job:

| Call | Answer |
|---|---|
| `POST /started/{name}` | How often it was called, as a number |
| `POST /cancelled/{name}` | The same |
| `POST /charges/{name}` | The same |
| `GET /released/{name}` | `true` or `false` |

[The Python program](../clients/python/conformance/worker.py) is a complete example.

## What is checked

| Check | Expected |
|---|---|
| Large numbers, text, lists and nulls | Arrive and return unchanged |
| Each kind of answer | Reaches the process |
| An unexpected exception | Uses up one retry each time, and ends as an incident with the message |
| The same message three times, and one that is no job at all | The work runs once |
| A job that takes longer than its lease | Keeps its lease and runs once |
| A cancelled process | The handler is told, and stops |
| A job that runs twice | Its run-once step happens once |
| An unknown outcome | The job is held, with the reason |
| SIGTERM during a job | The job is finished, then the program ends |
| The program is killed during a job | The job is held and does not run again |
| The orchestrator is away when the work is done | The answer is delivered later, and the work is not repeated |

The program uses these parts of the [API](../control-plane-api/src/main/resources/openapi/control-plane.yaml): registration, worker heartbeats, leases, steps and signing off.
