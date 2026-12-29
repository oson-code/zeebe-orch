"""What happens to one job."""

import threading
from collections.abc import Callable
from dataclasses import dataclass
from datetime import UTC, datetime
from decimal import Decimal
from typing import Any

import pytest

from conftest import FakeBroker, FakeOrchestrator, eventually
from zeebe_orch import BpmnError, Job, OutcomeUnknownError, StepNotDoneError, ZeebeOrch, activate, complete, correct, deny, error, fail

Message = Callable[..., bytes]


@pytest.fixture
def run(client: ZeebeOrch, broker: FakeBroker, message: Message) -> Callable[..., None]:
    """Runs a handler on one message and waits until it is over."""

    def once(handler: Any, body: bytes | None = None, **settings: Any) -> None:
        worker = client.open_worker("pay", handler, **settings)
        broker.send(message() if body is None else body)
        worker.close()

    return once


def test_should_claim_before_working_and_confirm_only_then(run: Any, orchestrator: FakeOrchestrator, broker: FakeBroker) -> None:
    seen: list[Any] = []

    def handle(job: Job) -> Any:
        first = next(path for _, path, _, _ in orchestrator.calls if path.startswith("/v1/leases/"))
        seen.extend(
            [
                first,
                len(broker.confirmed),
                job.key,
                job.variables["name"],
                job.headers,
                job.details.process_instance_key,
                job.idempotency_key,
            ]
        )
        return complete({"receipt": "r1"}, business_id="b")

    run(handle)

    assert seen == ["/v1/leases/d-1/heartbeat", 1, 9007199254740993, "O‘ktam", {"h": "v"}, 2251799813685251, "default:1"]
    answer = orchestrator.body("complete")
    assert answer["result"] == {"variables": {"receipt": "r1"}, "businessId": "b"}
    assert answer["lease"]["leaseToken"] == "t0ken"
    assert answer["lease"]["fencingEpoch"] == 7


@pytest.mark.parametrize("code", ["ALREADY_CLAIMED", "STALE_LEASE", "NOT_FOUND", "ALREADY_SETTLED"])
def test_should_skip_the_message_when_someone_else_has_the_job(
    run: Any, orchestrator: FakeOrchestrator, broker: FakeBroker, code: str
) -> None:
    orchestrator.on("heartbeat", (409, {"code": code, "message": "no", "traceId": None, "fields": {}}))

    run(lambda _: pytest.fail("it must not run"))

    assert len(broker.confirmed) == 1
    assert orchestrator.actions() == []


def test_should_leave_the_message_to_others_when_nobody_answers(
    run: Any, orchestrator: FakeOrchestrator, broker: FakeBroker, message: Message
) -> None:
    orchestrator.on("heartbeat", (503, None))

    run(lambda _: pytest.fail("it must not run"), message(claim_seconds=0.3))

    assert len(broker.returned) == 1
    assert broker.confirmed == []


@dataclass
class Receipt:
    id: str


@pytest.mark.parametrize(
    ("handler", "action", "content"),
    [
        (lambda _: None, "complete", {"result": {"variables": {}}}),
        (
            lambda _: complete({"r": Receipt("1"), "sum": Decimal("12.50")}),
            "complete",
            {"result": {"variables": {"r": {"id": "1"}, "sum": 12.5}}},
        ),
        (
            lambda _: fail("no", retries=2, backoff_seconds=1.5),
            "fail",
            {"failure": {"errorMessage": "no", "retries": 2, "retryBackoffMs": 1500}},
        ),
        (
            lambda _: error("E1", "bad", {"a": 1}),
            "bpmn-error",
            {"error": {"errorCode": "E1", "errorMessage": "bad", "variables": {"a": 1}}},
        ),
        (lambda _: deny("no"), "complete", {"result": {"taskResult": {"denied": True, "deniedReason": "no"}}}),
        (
            lambda _: correct(assignee="x", candidate_users={"y"}, due_date=datetime(2030, 1, 2, tzinfo=UTC)),
            "complete",
            {"result": {"taskResult": {"corrections": {"assignee": "x", "candidateUsers": ["y"], "dueDate": "2030-01-02T00:00:00+00:00"}}}},
        ),
        (
            lambda _: activate({"A": {"v": 1}}, cancel_others=True),
            "complete",
            {
                "result": {
                    "adHocResult": {
                        "activateElements": [{"elementId": "A", "variables": {"v": 1}}],
                        "completionConditionFulfilled": False,
                        "cancelRemainingInstances": True,
                    }
                }
            },
        ),
        (
            lambda _: {"r": 1},
            "abandon",
            {"reason": "the handler returned dict; return complete(...), fail(...) or nothing"},
        ),
        (
            lambda _: complete({"x": float("nan")}),
            "abandon",
            {"reason": "the answer cannot be sent as JSON: Out of range float values are not JSON compliant: nan"},
        ),
    ],
)
def test_should_send_the_right_answer_for_each_result(
    run: Any, orchestrator: FakeOrchestrator, handler: Any, action: str, content: Any
) -> None:
    run(handler)

    assert orchestrator.actions() == [action]
    assert {name: value for name, value in orchestrator.body(action).items() if name != "lease"} == content


@pytest.mark.parametrize(
    ("raised", "action", "content"),
    [
        (BpmnError("E1", "bad"), "bpmn-error", {"error": {"errorCode": "E1", "errorMessage": "bad"}}),
        (RuntimeError("boom"), "fail", {"failure": {"errorMessage": "RuntimeError: boom"}}),
        (OutcomeUnknownError("no answer from the bank"), "abandon", {"reason": "no answer from the bank"}),
        (
            BpmnError("E1", "bad", {"x": object()}),
            "abandon",
            {"reason": "the answer cannot be sent as JSON: object cannot be sent as JSON"},
        ),
    ],
)
def test_should_send_the_right_answer_for_each_error(
    run: Any, orchestrator: FakeOrchestrator, raised: Exception, action: str, content: Any
) -> None:
    def handle(_: Job) -> None:
        raise raised

    run(handle)

    assert orchestrator.actions() == [action]
    assert {name: value for name, value in orchestrator.body(action).items() if name != "lease"} == content


def test_should_repeat_the_answer_until_it_arrives(run: Any, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on("complete", (503, None), (502, None), (202, {}))
    runs: list[int] = []

    run(lambda _: runs.append(1))

    assert orchestrator.actions() == ["complete"] * 3
    assert runs == [1]


def test_should_tell_the_reason_when_an_answer_is_not_allowed(run: Any, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on(
        "complete", (422, {"code": "ANSWER_NOT_ALLOWED", "message": "a listener has no variables", "traceId": None, "fields": {}})
    )

    run(lambda _: complete({"a": 1}))

    assert orchestrator.body("fail")["failure"] == {"errorMessage": "a listener has no variables", "retries": 0}


def test_should_ask_a_person_when_the_answer_is_refused_for_another_reason(run: Any, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on("complete", (400, {"code": "INVALID_REQUEST", "message": "too large", "traceId": None, "fields": {}}))

    run(lambda _: complete({"a": 1}))

    assert orchestrator.actions() == ["complete", "abandon"]
    assert orchestrator.body("abandon")["reason"] == "the work is done, but its answer was refused: too large"


def test_should_keep_the_lease_and_tell_the_handler_when_the_job_is_cancelled(run: Any, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on("heartbeat", (200, {"cancelRequested": False}), (200, {"cancelRequested": False}), (200, {"cancelRequested": True}))
    cancelled: list[bool] = []

    run(lambda job: cancelled.append(job.wait_cancelled(5)))

    assert cancelled == [True]
    assert orchestrator.actions() == []


def test_should_do_a_step_only_once(run: Any, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on("begin", (200, {"status": "PROCEED", "result": None}), (200, {"status": "ALREADY_DONE", "result": "r1"}))
    charged: list[int] = []

    def charge() -> str:
        charged.append(1)
        return "r1"

    results: list[str] = []
    run(lambda job: results.append(job.once("charge / card", charge)))
    run(lambda job: results.append(job.once("charge / card", charge)))

    assert (charged, results) == ([1], ["r1", "r1"])
    assert orchestrator.actions() == ["begin", "finish", "complete", "begin", "complete"]
    assert any(path == "/v1/leases/d-1/effects/charge%20%2F%20card/begin" for _, path, _, _ in orchestrator.calls)


def test_should_send_nothing_when_nobody_knows_whether_a_step_happened(run: Any, orchestrator: FakeOrchestrator) -> None:
    orchestrator.on("begin", (200, {"status": "IN_DOUBT", "result": None}))

    run(lambda job: job.once("charge", lambda: pytest.fail("it must not run")))

    assert orchestrator.actions() == ["begin"]


def test_should_release_a_step_only_when_it_certainly_did_nothing(run: Any, orchestrator: FakeOrchestrator) -> None:
    def failing(problem: Exception) -> Callable[[], None]:
        def step() -> None:
            raise problem

        return step

    run(lambda job: job.once("charge", failing(StepNotDoneError("declined"))))
    run(lambda job: job.once("charge", failing(RuntimeError("lost"))))

    assert orchestrator.actions() == ["begin", "release", "fail", "begin", "fail"]


def test_should_only_try_out_a_copy(run: Any, orchestrator: FakeOrchestrator, broker: FakeBroker, message: Message) -> None:
    copies: list[int] = []

    run(
        lambda _: pytest.fail("not the real one"),
        message(mode="SHADOW", leaseToken=None),
        shadow_handler=lambda job: copies.append(job.key),
    )

    assert copies == [9007199254740993]
    assert len(broker.confirmed) == 1
    assert orchestrator.actions("") == []


@pytest.mark.parametrize("body", [b"", b"[]", b"{}", b"\xff\xfe", b'{"mode":"ACTIVE"}'])
def test_should_drop_what_is_not_a_job(run: Any, broker: FakeBroker, body: bytes) -> None:
    run(lambda _: pytest.fail("it must not run"), body)

    assert broker.confirmed == [body]


def test_should_ignore_fields_from_newer_orchestrators(run: Any, orchestrator: FakeOrchestrator, message: Message) -> None:
    run(lambda _: None, message(somethingNew={"a": 1}))

    assert orchestrator.actions() == ["complete"]


def test_should_stay_in_the_trace_of_the_job(run: Any, orchestrator: FakeOrchestrator) -> None:
    run(lambda job: job.wait_cancelled(0.2) and None)

    headers = [headers.get("traceparent", "") for _, path, _, headers in orchestrator.calls if path.startswith("/v1/leases/")]
    assert len(headers) > 2
    assert {trace.split("-")[1] for trace in headers} == {"a" * 32}


def test_should_never_show_secrets_when_a_job_is_logged(run: Any) -> None:
    texts: list[str] = []

    run(lambda job: texts.append(f"{job.envelope!r} {complete({'pin': 1234})!r}"))

    assert "t0ken" not in texts[0]
    assert "O‘ktam" not in texts[0]
    assert "1234" not in texts[0]


def test_should_run_jobs_side_by_side_but_not_more_than_allowed(client: ZeebeOrch, broker: FakeBroker, message: Message) -> None:
    running, most, lock = 0, 0, threading.Lock()

    def handle(_: Job) -> None:
        nonlocal running, most
        with lock:
            running += 1
            most = max(most, running)
        threading.Event().wait(0.05)
        with lock:
            running -= 1

    worker = client.open_worker("pay", handle, concurrency=3)
    for _ in range(9):
        broker.send(message())
    worker.close()

    assert most == 3
    eventually(lambda: running == 0)
