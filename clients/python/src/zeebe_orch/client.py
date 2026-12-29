"""The way in."""

import logging
import signal
import threading
import uuid
from collections.abc import Callable, Iterable, Mapping
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from typing import Any, Self

from ._calls import WorkerCalls
from ._http import Http
from ._job_run import Handler
from ._receiver import MessageReceiver
from ._tracing import find_tracing
from .answers import Answer
from .brokers import Broker, Channel, connect
from .camunda import CamundaApi
from .exceptions import MissingBrokerError
from .job import Job
from .worker import Worker

_log = logging.getLogger(__name__)


def _ignore(_: Job) -> Answer | None:
    return None


@dataclass(frozen=True, slots=True)
class _Description:
    job_type: str
    handler: Handler
    concurrency: int = 8
    only_with_headers: Mapping[str, str] = field(default_factory=dict)
    channel: tuple[str, str] | None = None
    canary: bool = False
    shadow_handler: Handler = _ignore


class ZeebeOrch:
    """
    Connects a program to the orchestrator.

    url: the orchestrator, such as https://orchestrator.example.com.
    token: the secret of this program, or a function that returns it.
    brokers: the addresses of the brokers that jobs arrive through, by name: redis, kafka, rabbitmq, activemq. Each needs the
        extra of the same name: pip install "zeebe-orch[redis]". Give a pair of address and options for more settings.
    environment: the Camunda environment.
    tenant_id: the Camunda tenant.
    name: names this program in the list of workers.
    capabilities: what this program can do, for job types that ask for something.
    metadata: notes for people who look at the list of workers.
    timeout: seconds to wait for an answer.
    """

    def __init__(
        self,
        url: str,
        token: str | Callable[[], str],
        brokers: Mapping[str, str | tuple[str, Mapping[str, Any]]],
        *,
        environment: str = "default",
        tenant_id: str = "<default>",
        name: str = "python-worker",
        capabilities: Iterable[str] = (),
        metadata: Mapping[str, str] | None = None,
        timeout: float = 10.0,
    ) -> None:
        self._tracing = find_tracing()
        self._http = Http(url, token if callable(token) else lambda: token, timeout, self._tracing)
        self._addresses = brokers
        self._environment = environment
        self._tenant_id = tenant_id
        self._name = name
        self._capabilities = list(capabilities)
        self._metadata = dict(metadata or {})
        self._descriptions: list[_Description] = []
        self._workers: list[Worker] = []
        self._brokers: dict[str, Broker] = {}
        self._lock = threading.Lock()

    def worker(self, job_type: str, **settings: Any) -> Callable[[Handler], Handler]:
        """Marks a function as the handler of a job type. It starts with start() or run(). Takes the settings of open_worker."""

        def remember(handler: Handler) -> Handler:
            self._descriptions.append(_Description(job_type, handler, **settings))
            return handler

        return remember

    def open_worker(
        self,
        job_type: str,
        handler: Handler,
        *,
        concurrency: int = 8,
        only_with_headers: Mapping[str, str] | None = None,
        channel: tuple[str, str] | None = None,
        canary: bool = False,
        shadow_handler: Handler = _ignore,
    ) -> Worker:
        """
        Starts a worker at once.

        concurrency: how many jobs run at the same time, each in a thread of its own.
        only_with_headers: takes only jobs whose BPMN element has these custom headers.
        channel: the broker and the destination, when the orchestrator should not choose.
        canary: takes a share of the jobs, on a channel of its own.
        shadow_handler: gets copies of jobs while the worker is tried out. What it returns is ignored.
        """
        return self._open(_Description(job_type, handler, concurrency, only_with_headers or {}, channel, canary, shadow_handler))

    def start(self) -> None:
        """Starts everything that worker() marked."""
        waiting, self._descriptions = self._descriptions, []
        for description in waiting:
            self._open(description)

    def run(self) -> None:
        """Starts everything, works until the program is asked to stop (SIGTERM or Ctrl+C), and finishes the current jobs."""
        asked = threading.Event()
        for number in (signal.SIGTERM, signal.SIGINT):
            signal.signal(number, lambda *_: asked.set())
        with self:
            self.start()
            asked.wait()
            _log.info("asked to stop, finishing the current jobs")

    def camunda(self, tenant_id: str | None = None) -> CamundaApi:
        """Camunda's REST API, with the rights of this program."""
        return CamundaApi(self._http, f"/v1/environments/{self._environment}/camunda/v2", tenant_id)

    def cluster(self) -> CamundaApi:
        """The API for the whole Camunda cluster, for programs that administer it."""
        return CamundaApi(self._http, f"/v1/environments/{self._environment}/camunda/cluster/v2")

    def close(self) -> None:
        """Finishes the current jobs and leaves."""
        with ThreadPoolExecutor(max_workers=max(1, len(self._workers))) as threads:
            for worker in self._workers:
                threads.submit(worker.close)
        for broker in self._brokers.values():
            broker.close()
        self._http.close()

    def __enter__(self) -> Self:
        return self

    def __exit__(self, *_: object) -> None:
        self.close()

    def _open(self, description: _Description) -> Worker:
        # new for every start, so two instances can never be taken for each other
        worker_id = f"{self._name}-{uuid.uuid4().hex[:8]}"
        receiver = MessageReceiver(
            worker_id, description.handler, description.shadow_handler, self._http, self.camunda(self._tenant_id), self._tracing
        )
        worker = Worker(
            worker_id,
            self._request(worker_id, description),
            WorkerCalls(self._http),
            lambda channel: self._broker(channel).subscribe(channel, worker_id, description.concurrency, receiver.handle),
        )
        worker.open()
        self._workers.append(worker)
        return worker

    def _request(self, worker_id: str, description: _Description) -> dict[str, Any]:
        channel = None if description.channel is None else {"transport": description.channel[0], "destination": description.channel[1]}
        return {
            "workerId": worker_id,
            "environment": self._environment,
            "tenantId": self._tenant_id,
            "jobTypes": [{"jobType": description.job_type, "headerMatchers": dict(description.only_with_headers)}],
            "channel": channel,
            "capabilities": self._capabilities,
            "canary": description.canary,
            "metadata": self._metadata,
        }

    def _broker(self, channel: Channel) -> Broker:
        with self._lock:
            if channel.transport not in self._brokers:
                self._brokers[channel.transport] = self._connect(channel.transport)
            return self._brokers[channel.transport]

    def _connect(self, transport: str) -> Broker:
        address = self._addresses.get(transport)
        if address is None:
            raise MissingBrokerError(f"the orchestrator sends these jobs through {transport}; add its address to brokers")
        uri, options = (address, {}) if isinstance(address, str) else address
        return connect(transport, uri, options)
