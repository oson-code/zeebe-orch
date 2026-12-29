"""The worker program of the conformance suite, written with the Python client. See docs/conformance.md."""

import logging
import os
from collections.abc import Callable

import httpx

from zeebe_orch import Answer, BpmnError, Job, OutcomeUnknownError, ZeebeOrch, complete, fail

SERVICE = os.environ["SERVICE_URL"]
BROKER = os.environ["BROKER"]

logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s %(message)s")
logging.getLogger("httpx").setLevel(logging.WARNING)
client = ZeebeOrch(
    os.environ["ORCHESTRATOR_URL"],
    os.environ["ORCHESTRATOR_TOKEN"],
    {BROKER: os.environ.get("BROKER_STOMP_URI") or os.environ["BROKER_URI"]},
    name="conformance",
)


def report(what: str, job: Job) -> int:
    count: int = httpx.post(f"{SERVICE}/{what}/{job.variables['name']}").json()
    return count


def echo(job: Job) -> Answer:
    return complete({"echo": job.variables.get("value"), "key": job.idempotency_key, "region": job.headers.get("region")})


def nothing(_: Job) -> None:
    return None


def failing(_: Job) -> Answer:
    return fail("failed on purpose", retries=0)


def error(_: Job) -> None:
    raise BpmnError("E1", "declined", {"reason": "limit"})


def bug(_: Job) -> None:
    raise RuntimeError("broken on purpose")


def work(job: Job) -> Answer | None:
    report("started", job)
    while not httpx.get(f"{SERVICE}/released/{job.variables['name']}").json():
        if job.wait_cancelled(0.1):
            report("cancelled", job)
            return None
    return complete({"worked": True})


def once(job: Job) -> Answer:
    receipt = job.once("charge", lambda: report("charges", job))
    return fail("again", retries=1, backoff_seconds=0) if job.attempt == 1 else complete({"receipt": receipt})


def unknown(job: Job) -> None:
    report("charges", job)
    raise OutcomeUnknownError("no answer from the bank")


CASES: dict[str, Callable[[Job], Answer | None]] = {
    "echo": echo,
    "nothing": nothing,
    "fail": failing,
    "error": error,
    "bug": bug,
    "work": work,
    "once": once,
    "unknown": unknown,
}


@client.worker(os.environ["JOB_TYPE"], concurrency=2)
def handle(job: Job) -> Answer | None:
    return CASES[job.variables["case"]](job)


client.run()
