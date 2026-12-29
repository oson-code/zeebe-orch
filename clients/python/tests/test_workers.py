"""How a worker follows the orchestrator."""

from collections.abc import Callable
from typing import Any

import pytest

from conftest import FakeBroker, FakeOrchestrator, eventually
from zeebe_orch import MissingBrokerError, RefusedError, WorkerState, ZeebeOrch
from zeebe_orch.brokers import connect
from zeebe_orch.brokers._kafka import PartitionProgress
from zeebe_orch.worker import Worker


def wish(state: str, reason: str | None = None) -> tuple[int, Any]:
    return 200, {"desiredState": state, "drainReason": reason}


def nothing(_: Any) -> None:
    return None


def test_should_describe_itself_when_it_registers(client: ZeebeOrch, orchestrator: FakeOrchestrator) -> None:
    worker = client.open_worker("pay", nothing, only_with_headers={"region": "uz"}, channel=("redis", "mine"), canary=True)

    request = orchestrator.body("register")
    assert request["workerId"] == worker.id
    assert request["jobTypes"] == [{"jobType": "pay", "headerMatchers": {"region": "uz"}}]
    assert (request["channel"], request["canary"]) == ({"transport": "redis", "destination": "mine"}, True)
    assert worker.state is WorkerState.RUNNING


def test_should_say_so_when_the_worker_is_not_accepted(client: ZeebeOrch, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on("register", (403, {"code": "DENY_GRANT", "message": "not this tenant", "traceId": None, "fields": {"tenantId": "x"}}))

    with pytest.raises(RefusedError, match=r"not this tenant.*tenantId") as refused:
        client.open_worker("pay", nothing)
    assert refused.value.code == "DENY_GRANT"


def test_should_wait_for_an_orchestrator_that_is_away(
    client: ZeebeOrch, orchestrator: FakeOrchestrator, monkeypatch: pytest.MonkeyPatch
) -> None:
    monkeypatch.setattr("zeebe_orch.worker._RETRY_SECONDS", 0.05)
    orchestrator.on("register", (503, None), (503, None), (200, orchestrator.registration()))

    worker = client.open_worker("pay", nothing)

    assert worker.state is WorkerState.CONNECTING
    eventually(lambda: worker.state is WorkerState.RUNNING)


def test_should_not_start_to_read_when_it_was_closed_while_registering(orchestrator: FakeOrchestrator) -> None:
    left: list[str] = []
    channels: list[Any] = []

    class Calls:
        def register(self, _: Any) -> Any:
            worker.close()
            return orchestrator.registration()

        def leave(self, worker_id: str) -> None:
            left.append(worker_id)

    calls: Any = Calls()
    worker = Worker("w", {}, calls, channels.append)
    worker.open()

    assert channels == []
    assert left == ["w", "w"]


def test_should_take_no_jobs_while_draining_and_come_back_afterwards(
    client: ZeebeOrch, orchestrator: FakeOrchestrator, broker: FakeBroker
) -> None:
    worker = client.open_worker("pay", nothing)

    orchestrator.on("workers/heartbeat", wish("DRAINING", "MANUAL"))
    eventually(lambda: worker.state is WorkerState.DRAINING and not broker.channels)
    orchestrator.on("workers/heartbeat", wish("RUNNING"))

    eventually(lambda: worker.state is WorkerState.RUNNING and broker.channels == ["jobs"])


def test_should_stay_away_when_a_person_stopped_it(client: ZeebeOrch, orchestrator: FakeOrchestrator, broker: FakeBroker) -> None:
    worker = client.open_worker("pay", nothing)

    orchestrator.on("workers/heartbeat", wish("STOPPED", "MANUAL"))

    eventually(lambda: worker.state is WorkerState.STOPPED and not broker.channels)


@pytest.mark.parametrize(
    "reply", [wish("STOPPED", "LOST"), (409, {"code": "FENCE_REJECT", "message": "old", "traceId": None, "fields": {}})]
)
def test_should_register_again_when_it_was_out_of_touch(
    client: ZeebeOrch, orchestrator: FakeOrchestrator, broker: FakeBroker, monkeypatch: pytest.MonkeyPatch, reply: Any
) -> None:
    monkeypatch.setattr("zeebe_orch.worker._RETRY_SECONDS", 0.05)
    worker = client.open_worker("pay", nothing)

    orchestrator.on("register", (200, orchestrator.registration("elsewhere")))
    orchestrator.on("workers/heartbeat", reply, wish("RUNNING"))

    eventually(lambda: broker.channels == ["elsewhere"] and worker.state is WorkerState.RUNNING)


def test_should_finish_the_current_job_before_leaving(
    client: ZeebeOrch, orchestrator: FakeOrchestrator, broker: FakeBroker, message: Callable[..., bytes]
) -> None:
    @client.worker("pay", concurrency=2)
    def slow(job: Any) -> None:
        job.wait_cancelled(0.3)

    client.start()
    broker.send(message())
    client.close()

    paths = [path for _, path, _, _ in orchestrator.calls]
    leaving = next(index for index, call in enumerate(orchestrator.calls) if call[0] == "DELETE")
    assert paths.index("/v1/leases/d-1/complete") > leaving
    assert any(path.endswith("/heartbeat") and path.startswith("/v1/workers") for path in paths[leaving:])


def test_should_name_what_is_missing(client: ZeebeOrch) -> None:
    client._addresses = {}
    with pytest.raises(MissingBrokerError, match="through fake"):
        client.open_worker("pay", nothing)
    with pytest.raises(MissingBrokerError, match="no support for pigeons"):
        connect("pigeons", "x", {})


def test_should_never_store_a_position_beyond_an_unconfirmed_record() -> None:
    progress = PartitionProgress()
    for offset in (5, 6, 7):
        progress.started(offset)

    assert progress.take_position() is None
    progress.confirmed(6)
    assert progress.take_position() == 5
    progress.confirmed(5)
    assert progress.take_position() == 7
    progress.confirmed(7)
    assert progress.take_position() == 8
    assert progress.take_position() is None


def test_should_reach_camunda_with_a_key_for_each_command(client: ZeebeOrch, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on("topology", (200, {"brokers": []}))

    assert client.camunda("t1").get("/topology") == {"brokers": []}
    client.camunda().command("POST", "/messages/publication", {"name": "m"}, idempotency_key="k")

    (_, first, _, headers), (_, second, body, more) = orchestrator.calls
    assert (first, headers["x-tenant-id"]) == ("/v1/environments/default/camunda/v2/topology", "t1")
    assert (second, body, more["idempotency-key"]) == ("/v1/environments/default/camunda/v2/messages/publication", {"name": "m"}, "k")
