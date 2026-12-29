# Monitoring

`make dev` starts everything with monitoring. Grafana is on http://localhost:23001 with data sources, dashboards and alerts already set up.

| Compose file | Adds |
|---|---|
| `compose.yaml` | The orchestrator and what it needs. Metrics are served, but nobody collects them |
| `compose.observability.yaml` | OpenTelemetry Collector, Prometheus, Loki, Tempo and Grafana. It also runs alone |
| `compose.logs.yaml` | Sends container logs to the collector and turns traces on |

## Follow one job

- **From the UI:** a job has buttons for its trace, its logs and its process in Operate.
- **From a graph:** the points on the latency graphs in Grafana open the trace of a job that took that long.
- **From a trace:** a span opens the log lines written during it, and a log line opens its trace.

A trace starts when a job is fetched and ends when Zeebe has the answer, with the worker's part in between. When a job runs again, the new trace links to the old one. Search in Tempo by `span.zeebe.job_key` or `span.zeebe.process_instance_key`.

Traces, logs and metrics never contain process variables, lease tokens or secrets. If a worker written in the UI prints a secret, its name appears in the log instead of its value.

## Dashboards

| Dashboard | Answers |
|---|---|
| Overview | Is everything working? Which jobs wait for a decision? How long do jobs take? |
| Routes and canaries | Which version gets how many jobs, and how do they do? |
| Workers | Who is alive, who went silent, and do workers keep up? |
| Runtimes | How do the workers written in the UI use processor and memory, and which limits do they hit? |
| Camunda | How are Zeebe and the connection to it doing? |

They come from `deploy/config/grafana/dashboards`. Changes made in Grafana are lost at the next start, so change the files.

## Alerts

The rules are in `deploy/config/prometheus/alerts.yaml`. **They only show in Grafana and Prometheus.** To be notified, add a contact point in Grafana or connect an Alertmanager.

| Alert | Do this |
|---|---|
| `JobsWaitForADecision` | Decide in the UI under Jobs |
| `JobsInQuarantine` | No worker took these jobs. Start one, then retry the incident in Operate |
| `JobTakesUnusuallyLong` | Check whether the worker hangs. Nothing is interrupted |
| `WorkersLost` | Look for crashes or restarts of the worker |
| `CanaryRolledBack` | The new version failed too often. Its share is back at the main version |
| `FetchingPaused` | Workers don't keep up. Start more |
| `BrokerDown`, `PublishingBehind` | Jobs wait in the database until the broker is back |
| `ZeebeDoesNotAcceptResults`, `CamundaDown` | Answers are stored and delivered later |
| `OrchestratorDown`, `RuntimeDown` | Look at the container's log |
| `VersionBroken` | The runtime's log says why the version can't start |

## With your own monitoring

**Metrics.** Prometheus scrapes `/actuator/prometheus` on port 8081 of the orchestrator and of both runtimes. `deploy/config/prometheus/prometheus.yaml` shows how. Metric names start with `zeebe_orch_`. Turn on exemplar storage in Prometheus for the links from graphs to traces.

**Traces.** Set these for the orchestrator and the runtimes:

```properties
MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED=true
OTEL_TRACES_ENDPOINT=http://collector:4318/v1/traces
TRACING_SAMPLING=0.1
```

Without the first one, no traces are sent. The last one is the share of jobs that are traced; the default is all of them.

**Logs.** With `LOG_FORMAT=logstash` the programs write JSON to the console, with `traceId`, `dispatchId`, `jobType`, `worker` and `version`. Collect it as you do for other containers. Use only the service, the environment and the level as labels in Loki; the rest would create too many streams.

**Links from the UI.** `TRACE_URL` and `LOGS_URL` are addresses in which `{traceId}` is replaced.

**The other way round:** to try this Grafana with programs that run elsewhere, start `docker compose -f compose.observability.yaml up -d` and send traces to http://localhost:24318 and logs (Docker's `fluentd` driver) to localhost:24224.

## When monitoring is down

Jobs go on as before. Programs drop traces they can't send, Docker keeps the logs, and Prometheus reads the counters again when it is back.

## Limits of the Compose files

Each part runs once, on one machine, with its data on local disks. Metrics and logs are kept for 7 days and traces for 3; `METRICS_RETENTION`, `LOGS_RETENTION` and `TRACES_RETENTION` in `.env` change that. `make check-config` checks the configuration files with the tools they belong to.
