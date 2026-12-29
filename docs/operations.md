# Operations

## What it needs

| | |
|---|---|
| Camunda | 8.10, self-managed or in the cloud, over gRPC and REST |
| PostgreSQL | 17. The one place where nothing may be lost |
| A broker | At least one of Redis, Kafka, RabbitMQ and ActiveMQ Classic. Workers written in the UI can use each of them. Without Redis, set `REDIS_URI` to nothing and `BROKER_DEFAULT` to another one |
| Java | Version 21, if you don't use the images |

`make images` builds the images. They are not published anywhere yet.

## Settings

Every setting is an environment variable. The Compose file shows them in use, and `deploy/compose/.env.example` explains those you are likely to change.

| Setting | Meaning |
|---|---|
| `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD` | PostgreSQL |
| `CAMUNDA_GRPC_ADDRESS`, `CAMUNDA_REST_ADDRESS` | Camunda |
| `CAMUNDA_AUTH_METHOD` | `none`, `basic` or `oidc`, with `CAMUNDA_CLIENT_ID`, `CAMUNDA_CLIENT_SECRET` and, for `oidc`, `CAMUNDA_TOKEN_URL` and `CAMUNDA_AUDIENCE` |
| `CAMUNDA_LEASES` | `false` when ordinary Zeebe workers share job types with zeebe-orch. Zeebe never gives them a job that once had a lease |
| `REDIS_URI`, `KAFKA_URI`, `RABBITMQ_URI`, `ACTIVEMQ_URI` | The brokers. One without an address is left out. The runtimes for JavaScript and Scala workers take the same variables and need every broker that such a worker uses |
| `BROKER_DEFAULT` | The broker for workers that don't ask for one |
| `MAVEN_REPOSITORY`, `MAVEN_USERNAME`, `MAVEN_PASSWORD` | Where the Scala runtime gets libraries: Maven Central, or your own mirror |
| `SCALA_SANDBOX_MEMORY`, `SCALA_SANDBOX_FILES` | Memory of the Scala sandbox (2 GB), and the part of it for compiled workers and their libraries (256 MB) |
| `SECRETS_ACTIVE_KEY`, `SECRETS_KEYS_<NAME>` | [Encryption of secrets](security.md#secrets-of-workers) |
| `RUNTIME_TOKEN` | The token of the runtimes, the same in the orchestrator and in them. Changing it replaces the old one |
| `JOB_FLOW_CANCEL_CHECK` | How soon a worker learns that its process was cancelled. 30 seconds by default |
| `JOB_FLOW_HIGH_MARK`, `JOB_FLOW_LOW_MARK` | Waiting jobs of one type at which fetching stops and goes on: 100 and 50 |
| `JOB_FLOW_KEEP_FINISHED`, `JOB_FLOW_KEEP_EFFECTS` | How long finished runs (30 days) and results of steps (365 days) are kept |

**Several Camunda clusters or physical tenants** are several environments: `SERVICES_CAMUNDA_ENVIRONMENTS_<NAME>_GRPC_ADDRESS` and so on.

**Per job type,** in the UI under Routes: how long a lease lasts, how long a silent worker may take to come back, how long a job may wait for a worker, and whether it is safe to repeat.

## High availability

The Compose files run everything once, on one machine. For more:

- **Orchestrator:** run two or more behind a load balancer. They share their work through PostgreSQL. Sessions are there too, so any of them can answer any call. If one crashes, the others go on with its runs. Only jobs that it had just fetched and not stored yet wait until Zeebe offers them again, which takes as long as the route's job timeout: 2 minutes by default.
- **PostgreSQL:** needs a replica with failover that loses no confirmed transaction (synchronous replication). A lost transaction can mean a repeated run.
- **Broker:** if it loses messages, jobs that nobody claimed are sent again after their waiting time. No job is lost, only time.
- **Runtimes:** run several. Each runs every version, so a version's limit on jobs at once counts per runtime.

**While the orchestrator is away,** no jobs are handed out. Running workers keep working, and the clients deliver their answers when it is back. Workers get their full time again before any of them counts as lost.

## Backups

- **PostgreSQL** is the only thing to back up here. It holds runs, answers not yet delivered, results of steps, routes, code, users and the audit log.
- **The encryption key,** kept somewhere else.

After restoring an old backup, results of steps that were stored later are missing. Look at the held jobs before you let any of them run again.

## Upgrades

The orchestrator brings the database to its own version when it starts. Stop all replicas, make a backup, and start the new version. Running workers wait meanwhile. Mixed versions side by side aren't tested.

## Everyday tasks

| Task | How |
|---|---|
| A job waits for a decision | **Jobs**, open it, and find out from the other system whether the work was done. Then choose complete, run again or fail. The reason goes into the audit log. After "fail" the incident stays in Operate |
| A job is in quarantine | Start a worker for it, then retry the incident in Operate |
| Stop a worker for maintenance | **Workers → Drain.** It takes no new jobs and finishes the current ones |
| Cut a worker off at once | **Workers → Evict.** Its later answers are refused, and its running jobs are held or run again |
| Introduce a new version | Register it as a canary or deploy it with a small share, watch it, and raise its share under **Routes**. Turn on the canary guard to have it taken back automatically |
| Debug one process | **Routes → Pins** sends one process instance to a pool of your choice |

## Sizing

- **Orchestrator:** 1 GB of memory. The Compose stack finishes a two-step process in 2 to 3 seconds, most of it waiting for Zeebe's exporter and polling. It hasn't been load-tested.
- **JavaScript runtime:** the memory limit of every version adds up, and so do its jobs at once.
- **Scala sandbox:** each version is a process and needs about 100 MB more than its own memory limit. `SCALA_SANDBOX_MEMORY` sets the size of the container, 2 GB by default.

## If something doesn't work

| Symptom | Cause |
|---|---|
| A worker is refused with "a canary needs its own channel.destination" | A version that runs beside another one must read a channel of its own |
| A worker is refused with a conflict | Another version already serves the job type. Use the same channel to join it, or register as a canary |
| Jobs aren't fetched | No pool with a living worker, too many jobs waiting (`FetchingPaused`), or no route |
| The Scala sandbox doesn't start | It needs the capabilities `SETUID`, `SETGID`, `CHOWN` and `KILL`, and memory for one more process |
| Nobody is an administrator with single sign-on only | Set `OIDC_ADMIN_ROLE` |
| An incident says "zeebe-orch cannot store this job" | A variable holds the character NUL, which PostgreSQL refuses. Correct the variable in Operate, then retry the incident |
| Camunda's secrets, clock or user commands answer 403 | [Those areas are closed](security.md#camundas-api) until you open them |
