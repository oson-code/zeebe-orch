"""An orchestrator that answers as told, and a broker that is only a list."""

import json
import threading
from collections.abc import Callable, Iterator
from datetime import UTC, datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any

import pytest

from zeebe_orch import ZeebeOrch
from zeebe_orch.brokers import Channel, Slots

Reply = tuple[int, Any]


class FakeOrchestrator:
    """Notes every call. Answers can be prepared by the end of the path; several are given one after the other."""

    def __init__(self) -> None:
        self.calls: list[tuple[str, str, Any, dict[str, str]]] = []
        self.replies: dict[str, list[Reply]] = {
            "register": [(200, self.registration())],
            "workers/heartbeat": [(200, {"desiredState": "RUNNING", "drainReason": None})],
            "heartbeat": [(200, {"cancelRequested": False})],
            "begin": [(200, {"status": "PROCEED", "result": None})],
        }
        self._lock = threading.Lock()
        fake = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def _answer(self) -> None:
                length = int(self.headers.get("Content-Length") or 0)
                body = json.loads(self.rfile.read(length)) if length else None
                headers = {name.lower(): value for name, value in self.headers.items()}
                status, answer = fake.reply(self.command, self.path, body, headers)
                content = b"" if answer is None else json.dumps(answer).encode()
                self.send_response(status)
                self.send_header("Content-Length", str(len(content)))
                self.end_headers()
                self.wfile.write(content)

            do_GET = do_POST = do_PATCH = do_DELETE = _answer

            def log_message(self, *_: Any) -> None:
                pass

        self._server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self._server.daemon_threads = True
        self._server.handle_error = lambda *_: None  # type: ignore[method-assign]
        threading.Thread(target=self._server.serve_forever, args=(0.01,), daemon=True).start()
        self.url = f"http://127.0.0.1:{self._server.server_port}"

    @staticmethod
    def registration(destination: str = "jobs", heartbeat: float = 0.05) -> dict[str, Any]:
        channel = {
            "transport": "fake",
            "destination": destination,
            "consumerGroup": "g",
            "jobType": "pay",
            "poolId": "p",
            "decision": "MERGE",
        }
        return {"workerId": "w", "ownerEpoch": 1, "heartbeatIntervalSeconds": heartbeat, "subscriptions": [channel]}

    def on(self, action: str, *replies: Reply) -> None:
        self.replies[action] = list(replies)

    def reply(self, method: str, path: str, body: Any, headers: dict[str, str]) -> Reply:
        action = path.rsplit("/", 1)[-1]
        with self._lock:
            self.calls.append((method, path, body, headers))
            key = "workers/heartbeat" if path.startswith("/v1/workers/") and action == "heartbeat" else action
            waiting = self.replies.get(key, [(202, {})])
            return waiting.pop(0) if len(waiting) > 1 else waiting[0]

    def actions(self, but: str = "heartbeat") -> list[str]:
        with self._lock:
            return [path.rsplit("/", 1)[-1] for _, path, _, _ in self.calls if path.startswith("/v1/leases/") and not path.endswith(but)]

    def body(self, action: str) -> Any:
        return next(body for _, path, body, _ in self.calls if path.endswith(f"/{action}"))

    def close(self) -> None:
        self._server.shutdown()
        self._server.server_close()


class FakeBroker:
    """Hands messages to whoever subscribed."""

    def __init__(self) -> None:
        self.confirmed: list[bytes] = []
        self.returned: list[bytes] = []
        self.channels: list[str] = []
        self._slots: dict[str, Slots] = {}

    def subscribe(self, channel: Channel, _consumer: str, concurrency: int, handler: Any) -> "FakeSubscription":
        self._slots[channel.destination] = Slots(handler, concurrency)
        self.channels.append(channel.destination)
        return FakeSubscription(self, channel.destination, self._slots[channel.destination])

    def send(self, body: bytes, destination: str = "jobs") -> None:
        slots = self._slots[destination]
        assert slots.acquire(5)
        slots.run(body, lambda: self.confirmed.append(body), lambda: self.returned.append(body))

    def close(self) -> None:
        pass


class FakeSubscription:
    def __init__(self, broker: FakeBroker, destination: str, slots: Slots) -> None:
        self._broker = broker
        self._destination = destination
        self._slots = slots

    def stop(self) -> None:
        if self._destination in self._broker.channels:
            self._broker.channels.remove(self._destination)

    def close(self) -> None:
        self.stop()
        while not self._slots.idle:
            threading.Event().wait(0.01)


@pytest.fixture
def orchestrator() -> Iterator[FakeOrchestrator]:
    fake = FakeOrchestrator()
    yield fake
    fake.close()


@pytest.fixture
def broker(monkeypatch: pytest.MonkeyPatch) -> FakeBroker:
    fake = FakeBroker()
    monkeypatch.setattr("zeebe_orch.client.connect", lambda *_: fake)
    return fake


@pytest.fixture
def client(orchestrator: FakeOrchestrator, broker: FakeBroker) -> Iterator[ZeebeOrch]:
    with ZeebeOrch(orchestrator.url, "secret", {"fake": "x"}, timeout=2) as connected:
        yield connected


@pytest.fixture
def message() -> Callable[..., bytes]:
    """Makes a job message; arguments replace its fields."""

    def make(claim_seconds: float = 5, **fields: Any) -> bytes:
        claim_by = (datetime.now(UTC) + timedelta(seconds=claim_seconds)).isoformat().replace("+00:00", "Z")
        details = {
            "kind": "BPMN_ELEMENT", "listenerEvent": "", "processInstanceKey": "2251799813685251", "rootProcessInstanceKey": None, "bpmnProcessId": "p",
            "processDefinitionKey": "3", "processDefinitionVersion": 1, "elementId": "task", "elementInstanceKey": "4", "retries": 3, "priority": 0,
            "tags": ["a"], "businessId": None, "physicalTenantId": None, "userTask": None, "documents": [],
        }  # fmt: skip
        envelope = {
            "specVersion": "1", "mode": "ACTIVE", "dispatchId": "d-1", "leaseToken": "t0ken", "fencingEpoch": 7, "attempt": 1, "idempotencyKey": "default:1",
            "environment": "default", "tenantId": "<default>", "jobType": "pay", "jobKey": "9007199254740993", "deadline": claim_by,
            "lease": {"claimBy": claim_by, "ttlSeconds": 60, "heartbeatSeconds": 0.05}, "job": details, "traceparent": f"00-{'a' * 32}-{'b' * 16}-01",
            "tracestate": None, "headers": {"h": "v"}, "variables": {"sum": 5, "name": "O‘ktam", "nothing": None},
        }  # fmt: skip
        return json.dumps({**envelope, **fields}).encode()

    return make


def eventually(check: Callable[[], bool], seconds: float = 5) -> None:
    """Waits until something is true."""
    end = datetime.now(UTC) + timedelta(seconds=seconds)
    while not check():
        assert datetime.now(UTC) < end, "it did not happen in time"
        threading.Event().wait(0.01)
