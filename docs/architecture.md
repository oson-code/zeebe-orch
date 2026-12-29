# Architecture

## The path of a job

```mermaid
sequenceDiagram
    participant Z as Zeebe
    participant O as Orchestrator
    participant P as PostgreSQL
    participant B as Broker
    participant W as Worker

    O->>Z: fetch jobs with a lease
    Z-->>O: job
    O->>P: run and outgoing message, in one transaction
    O->>B: publish
    B->>W: message
    W->>O: first heartbeat = claim
    Note over W,O: only one claim succeeds
    loop while it works
        W->>O: heartbeat
        O->>Z: extend the job's timeout
    end
    W->>O: answer
    O->>P: store the answer
    O-->>W: accepted
    O->>Z: complete, fail or throw the error
```

1. **Fetch.** The orchestrator asks Zeebe for jobs only while workers have room for them. Broker queues stay short this way, and Zeebe's own priority order counts.
2. **Route.** A route picks the pool of workers. See [Routing](#routing).
3. **Store, then send.** The run and its message are saved in one transaction, and published afterwards. If the orchestrator dies in between, the message is sent when it is back, or by another replica.
4. **Claim.** The first heartbeat claims the run for one worker. A second worker that got the same message is refused and skips it. This step is mandatory.
5. **Work.** The worker sends heartbeats, and the orchestrator keeps extending Zeebe's timeout. There is no time limit; an alert points out unusually long jobs.
6. **Answer.** The answer is stored first and then delivered to Zeebe, as often as needed. Repeating the same answer is harmless; a different one is refused.

## When something goes wrong

| What happens | What the orchestrator does |
|---|---|
| The job is slow, and its worker is alive | Keeps extending Zeebe's timeout |
| Zeebe offers the job again, for example after an outage of the orchestrator | Recognises the job and attaches the new lease to the run in progress. No worker is told |
| The worker finished, but Zeebe can't be reached | Keeps the answer and delivers it later |
| The broker delivers a message twice | One claim succeeds, the other worker skips the message |
| Nobody claimed the job in time | Sends it again. Nobody started it, so this is safe |
| The orchestrator was down and heartbeats failed | Gives running workers their full time again before any lease can end |
| The worker went silent in the middle of the job | Waits for it to come back. After that the job is **held** for a person, or run again if its type is marked safe to repeat |
| A sandbox stopped the code at a limit | The same: held, or run again if marked safe |
| No worker takes the job after many attempts | Puts it in quarantine, and it becomes an incident in Operate |

A held job shows up in the UI and as an incident in Operate. An operator decides whether it is done, runs again or fails. Retrying the incident in Operate counts as "run again".

**The limit:** nobody can guarantee that a call to another system happens exactly once when the worker dies in the middle of it. The orchestrator never repeats such a call silently. Two things close the rest of the gap:

- **The idempotency key** in every message stays the same for all runs of a job. Pass it on to payment providers and other systems.
- **Steps that run once** (`once("charge", …)` in every client) store their result. A later run skips finished steps. If a step was started and nobody knows whether it happened, the job is held, even when its type is marked safe.

## Routing

A **pool** is a group of workers that read the same channel of a broker. A **route** sends the jobs of one type, tenant and environment to pools. For each job, the first rule that fits decides:

1. A **pin**, which sends one job type or one process instance to a pool for a limited time. When its pool can't take jobs, normal routing applies, unless the pin is strict.
2. The route with the **most matching BPMN headers**. Two routes that could tie are refused when you save them.
3. The **weights** of the route's pools, which add up to 100 %. While the weights stay the same, all jobs of one type in a process instance go to the same pool. Changing the weights can move a process instance that is already running, so both versions must be able to handle it.
4. The **fallback pool**, if the route allows it.
5. Otherwise the job goes back to Zeebe and is tried again later.

When a pool drains or fails, only its own share moves to the other pools.

**Canary guard:** when a canary fails, throws BPMN errors or loses workers too often, or its queue grows too long, its share goes back to the main version. The limits belong to the route.

**A new worker for a job type that already has one** joins the pool when it uses the same channel, starts as a canary without jobs when it asks for that, and is refused otherwise.

## Two layers of protection

- **Between worker and orchestrator:** every run has a secret lease token and a number that only grows. An answer from an old run, an evicted worker or a second worker is refused in the database, in a single statement.
- **Between orchestrator and Zeebe:** Camunda 8.10 gives each activation a lease of its own. The orchestrator uses it, so an answer can't reach a job that someone else activated meanwhile.

A lease here always ends before Zeebe's timeout does. Leases of Zeebe can be switched off per environment, which is needed when ordinary Zeebe workers share a job type with zeebe-orch.

## Modules

| Module | Contains |
|---|---|
| `transport-spi` | The message format, the interface for brokers, and the contract test that every adapter passes |
| `transport-redis`, `-kafka`, `-rabbitmq`, `-activemq` | One adapter each |
| `routing-engine` | Matching, weights, conflicts and the life cycle of workers, in plain Java |
| `dispatch-ledger` | The database schema (Liquibase) and every change of a run's state |
| `zeebe-listener-core` | Fetching and settling jobs. The only module with Camunda's client library, which a test enforces |
| `control-plane-api` | OpenAPI 3.1, Protobuf and the types of both |
| `orchestrator-app` | The service: worker, lease and admin API, Camunda gateway, sign-in |
| `orchestrator-ui` | The admin UI |
| `worker-runtime-core`, `-js`, `-scala` | Run the workers written in the UI. They use the same lease API as every other worker, and can't reach Zeebe |
| `clients` | Java, Spring Boot and Python |
| `e2e-tests` | The conformance suite, and tests with everything running |

## Adding a broker

Implement `TransportFactory` from `transport-spi`, name the class in `META-INF/services/uz.osoncode.zeebeorch.transport.adapter.TransportFactory`, and put the JAR on the class path of the orchestrator and of the workers. Extend `TransportContract` in a test: it checks delivery, confirmation, redelivery, several consumers, large messages and outages.

## Decisions worth knowing

- **PostgreSQL decides, not the broker.** Brokers deliver at least once, and some reorder messages. Every rule about who may run or answer a job is a row lock or a unique index, so it holds with several orchestrators.
- **The database clock counts,** not the clocks of the servers.
- **A trace covers one job, not a whole process.** Zeebe carries no trace context from one job to the next. All jobs of a process are found by its process instance key.
- **Canary decisions read the database, not Prometheus,** so they work without monitoring.
- **JavaScript runs in GraalJS isolates** and not in `isolated-vm`, which is in maintenance mode. **Scala runs in its own process per version,** compiled in a container without network and secrets, because Scala macros run code while compiling.
