"""The calls of a worker, by their names in the API."""

from collections.abc import Mapping
from dataclasses import dataclass
from typing import Any
from urllib.parse import quote

from ._http import Http
from .answers import Answer


@dataclass(frozen=True, slots=True)
class Lease:
    """Proves that a job is ours."""

    worker_id: str
    claim_id: str
    token: str
    epoch: int

    def to_json(self) -> dict[str, Any]:
        return {"workerId": self.worker_id, "claimId": self.claim_id, "leaseToken": self.token, "fencingEpoch": self.epoch}


class LeaseCalls:
    """The calls about one job."""

    def __init__(self, http: Http, dispatch_id: str, lease: Lease) -> None:
        self._http = http
        self._path = f"/v1/leases/{dispatch_id}"
        self._lease = lease.to_json()

    def heartbeat(self) -> bool:
        """Returns whether the work has become pointless."""
        return bool(self._post("heartbeat")["cancelRequested"])

    def answer(self, answer: Answer) -> None:
        self._post(answer.action, **answer.content)

    def change(self, changes: Mapping[str, Any]) -> None:
        self._http.call("PATCH", f"{self._path}/job", {"lease": self._lease, **changes})

    def begin_step(self, name: str, token: str) -> Mapping[str, Any]:
        begun: Mapping[str, Any] = self._step(name, "begin", beginToken=token)
        return begun

    def finish_step(self, name: str, result: Any) -> None:
        self._step(name, "finish", result=result)

    def release_step(self, name: str) -> None:
        self._step(name, "release")

    def _step(self, name: str, action: str, **content: Any) -> Any:
        return self._post(f"effects/{quote(name, safe='')}/{action}", **content)

    def _post(self, action: str, **content: Any) -> Any:
        return self._http.post(f"{self._path}/{action}", {"lease": self._lease, **content})


class WorkerCalls:
    """The calls about the worker itself."""

    def __init__(self, http: Http) -> None:
        self._http = http

    def register(self, request: Mapping[str, Any]) -> Mapping[str, Any]:
        registered: Mapping[str, Any] = self._http.post("/v1/workers/register", request)
        return registered

    def heartbeat(self, worker_id: str, epoch: int) -> Mapping[str, Any]:
        wish: Mapping[str, Any] = self._http.post(f"/v1/workers/{worker_id}/heartbeat", {"ownerEpoch": epoch})
        return wish

    def leave(self, worker_id: str) -> None:
        self._http.call("DELETE", f"/v1/workers/{worker_id}")
