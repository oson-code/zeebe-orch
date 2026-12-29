# zeebe-orch

A gateway between Camunda 8 and your job workers. It keeps a running job running, so slow work isn't done twice.

When a job outlasts its timeout, Zeebe gives it to another worker. If that job charges a card, the customer pays twice. zeebe-orch is the only program that talks to Zeebe. Workers get their jobs from a message broker and answer over HTTP or gRPC, and a job whose outcome is unknown waits for a person instead of being repeated.

```mermaid
flowchart LR
    Z[Camunda 8 / Zeebe] <--> O[zeebe-orch]
    O <--> P[(PostgreSQL)]
    O --> B{{Redis · Kafka<br>RabbitMQ · ActiveMQ}}
    B --> E[Your workers<br>any language]
    B --> M[Workers written in the UI<br>JavaScript, Scala]
    E -- claim, heartbeat, answer --> O
    M -- claim, heartbeat, answer --> O
```

**In development.** There is no release yet.

## What it does

- **Protects from repeated runs.** [What happens when something goes wrong](docs/architecture.md#when-something-goes-wrong) lists every case.
- **Routes jobs** by job type, tenant and BPMN headers, and splits them by weight. A canary version is taken out of traffic when it fails too often.
- **Runs workers that you write in the browser,** in JavaScript with npm libraries or in Scala with Maven libraries, each version in its own sandbox.
- **Supports all of Zeebe 8.10:** every kind of job, and Camunda's whole REST API through one address with its own permissions and audit log. See [the coverage list](docs/zeebe-coverage.md).
- **Shows what happens:** an admin UI in English, Russian and Uzbek, and Grafana with metrics, traces and logs that link to each other.

## Try it

You need Docker with Compose, `make`, and about 6 GB of free memory. Nothing else is installed on your machine.

```bash
make dev
```

This builds everything and starts it together with a local Camunda 8.10. The first time takes several minutes, mostly for downloads. Passwords are created in `deploy/compose/.env`.

| | Address | Sign in |
|---|---|---|
| UI | http://localhost:23000 | `admin`, `FIRST_ADMIN_PASSWORD` |
| Grafana | http://localhost:23001 | `admin`, `GRAFANA_PASSWORD` |
| Operate | http://localhost:28088/operate | `demo`, `demo` |
| API | http://localhost:28080 | |

`make smoke` checks the installation from end to end in under a minute. `make down` stops it and keeps the data.

## Write a worker

| | |
|---|---|
| Spring Boot | [Annotated methods](clients/spring-boot-starter/README.md), also with Camunda's own annotations and types |
| Java | [The Java client](clients/java/README.md) |
| Python | [The Python client](clients/python/README.md) and [a program to try](examples/python-worker) |
| In the browser | [JavaScript and Scala](docs/writing-workers.md) |
| All together | [An order process](examples/order) with error events, a called process, and workers in three languages |
| Any other language | [The lease API](control-plane-api/src/main/resources/openapi/control-plane.yaml) (OpenAPI 3.1) or [gRPC](control-plane-api/src/main/resources/proto/zeebeorch/v1/worker.proto), and [the conformance suite](docs/conformance.md) to check your client |

## Read more

- [Architecture](docs/architecture.md): the path of a job, the modules, and the reasons behind them
- [Operations](docs/operations.md): settings, high availability, backups, upgrades and everyday tasks
- [Security](docs/security.md): sign-in, roles, secrets and what the sandboxes protect from
- [Monitoring](docs/observability.md): dashboards, alerts, and how to use your own Grafana
- [Database schema](docs/schema.sql), generated from the Liquibase changelog
- [Open points](TODO.md)

## Work on it

Every tool runs in Docker.

```bash
make test          # unit tests of every part
make it            # integration tests on real PostgreSQL, Camunda and brokers
make verify        # everything
```

Integration tests give their container access to Docker, which means control of Docker on your machine. `make help` lists the rest.

## Licence

[MIT](LICENSE). The fonts of the landing page have [their own](site/fonts/LICENSE.txt).

Zeebe and Camunda are trademarks of Camunda Services GmbH. This project is independent of Camunda.
