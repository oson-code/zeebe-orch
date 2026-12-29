# Workers written in the UI

Small workers don't need a program of their own. Write them in the UI under **Code workers**, in JavaScript or Scala. The orchestrator builds them, runs them in a sandbox, and puts a new version into service without a restart.

1. **New code worker:** give it a name, a language and the job type.
2. **Write a version.** Below the code you set its libraries, the broker that brings its jobs, the hosts it may call, its secrets, its rights in Camunda and its limits.
3. **Deploy it with a share of the jobs.** The first version gets all of them. Give a later one 5 or 10 % first, and raise its share under Routes.

A version never changes. Editing makes a new one, and the old one stays, so going back is a matter of moving the shares.

## JavaScript

```js
import { addDays, formatISO } from 'date-fns'

export default async function (job, ctx) {
  const receipt = await ctx.once('charge', async () => {
    const answer = await ctx.http.post('https://payments.example.com/charges', {
      json: { amount: job.variables.amount, account: job.variables.account },
      headers: { Authorization: ctx.secrets.API_KEY, 'Idempotency-Key': job.idempotencyKey },
    })
    if (!answer.ok) throw new StepNotDone(`the bank said ${answer.status}`)
    return answer.json()
  })
  return { receipt, refundableUntil: formatISO(addDays(new Date(), 14)) }
}
```

What the function returns becomes process variables. `StepNotDone` says that the step certainly didn't happen; here the bank refused it.

### Libraries

Add a library with its exact version under **Libraries**, for example `date-fns` `4.1.0`, and import it. Its own dependencies come along.

- **Works:** libraries that only calculate, format, parse or validate, and those that use `fetch`. `buffer`, `events`, `path` and `util` are there too.
- **Doesn't work:** libraries that need Node.js itself, such as database drivers or anything with files, sockets or native code. The build says so.
- Code and libraries together may have up to 10 MB. Installation scripts of packages are never run.

### What code can use

There are no files, no environment variables and no Node.js. Available are `fetch`, timers, `crypto.randomUUID`, `TextEncoder`, `structuredClone`, `console` and the language itself.

## Scala

```scala
import zeebeorch.*

case class Payment(amount: Long, account: String) derives ReadWriter
case class Receipt(id: String) derives ReadWriter

object ChargeCard extends Worker:
  def handle(job: Job, ctx: Ctx): Answer =
    val payment = job.as[Payment]
    val receipt = ctx.once("charge"):
      val answer = ctx.http.post(
        "https://payments.example.com/charges",
        json = payment,
        headers = Map("Authorization" -> ctx.secrets("API_KEY"), "Idempotency-Key" -> job.idempotencyKey)
      )
      if !answer.ok then throw StepNotDone(s"the bank said ${answer.status}")
      answer.as[Receipt]
    complete(receipt)
```

This is Scala 3. One object serves many jobs at the same time, so keep nothing about a job in its fields.

### Libraries

Add a Maven artifact with its exact version under **Libraries**, and import it. What it needs itself comes along.

| | Name | Version |
|---|---|---|
| A Scala library | `org.typelevel::cats-core` | `2.13.0` |
| A Java library | `org.apache.commons:commons-text` | `1.14.0` |

- **Works:** libraries that calculate, format, parse or validate. Macros work too.
- **Doesn't work:** clients for databases, brokers or HTTP, because the sandbox has no network. Use `ctx.http` for calls outside.
- **Already there:** `upickle`, `ujson` and Scala's own library, in the versions of the runtime.
- The libraries of a version may have up to 20 MB together. The build says `No space left on device` when one is far larger.
- Libraries are stored with the version, so it still runs when the repository is gone.

## The job

| | |
|---|---|
| `job.variables` | The process variables. In Scala, `job.as[T]` reads them into a case class |
| `job.headers` | The headers of the BPMN element |
| `job.idempotencyKey` | The same for every run of this job. Pass it on to other systems |
| `job.attempt` | 1 for the first run |
| `job.details` | Everything else: process instance, element, retries, user task and more |

JavaScript numbers are exact up to 2⁵³. Let the process pass larger ones as text.

## What `ctx` offers

| | |
|---|---|
| `ctx.http` | `get`, `post`, `put`, `patch`, `delete` with `json`, `query` and `headers`. A status like 404 is an answer, not an error |
| `ctx.once(name, step)` | Does a step that must happen once, and keeps its result for later runs |
| `ctx.camunda` | Camunda's REST API: `get`, `search`, `post` and others, within the rights of this version |
| `ctx.secrets` | The secrets that this version was given |
| `ctx.log` | `debug`, `info`, `warn`, `error`. The lines are in Loki with the job's trace. Secrets are replaced |
| `ctx.cancelled()` | Whether the process was cancelled meanwhile |
| `ctx.change(…)` | Changes the job's retries or priority |

## Answers

| JavaScript | Scala | What happens |
|---|---|---|
| return an object, or `ctx.complete({…})` | `complete(value)` | The job is done, with these variables |
| `ctx.fail('…', { retries, backoffMs })` | `fail("…")` | The job runs again, or becomes an incident when no retries are left |
| `throw new BpmnError('CODE')` | `throw BpmnError("CODE")` | An error event in the process catches it |
| `throw new OutcomeUnknown('…')` | `throw OutcomeUnknown("…")` | The job is held for a person |
| any other exception | any other exception | Like `fail`, with one retry less |
| `ctx.deny('…')`, `ctx.correct({…})` | `deny("…")`, `correct(…)` | For user task listeners |
| `ctx.activate([{ elementId: '…' }])` | `activate(Seq(…))` | For ad-hoc sub-processes |

**If the result can't become variables,** for example because the code returned a list, the job is held when the code has already changed something outside. Running it again would do that twice.

**When a call gets no answer,** for example because of a timeout, nobody knows whether it had an effect. If your code doesn't catch that error, the job is held and not repeated. Reading calls (`GET`) are the exception, because they change nothing.

## Brokers

A version gets its jobs through the orchestrator's default broker, or through the one you choose. The runtime needs the address of that broker too: set `KAFKA_URI`, `RABBITMQ_URI` or `ACTIVEMQ_URI` for both. Without it, the version doesn't start, and the runtime's log says why.

## Limits

| | Default | Up to |
|---|---|---|
| Time for one job | 60 s | 24 h |
| Processor time for one job | 10 s | 1 h |
| Memory | 128 MB | 2 GB |
| Log output of one job | 64 KB | 1 MB |
| Jobs at once in each runtime | 4 | 100 |

Code that goes over its time or memory is stopped. Its job is held, because it may have done something already, or run again if its type is marked safe to repeat.

A version may call only the hosts on its list, and never addresses inside your network, unless whoever runs the orchestrator opens them with `EGRESS_OPENED_HOSTS`.
