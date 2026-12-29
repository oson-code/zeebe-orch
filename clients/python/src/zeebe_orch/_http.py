"""HTTP calls to the orchestrator."""

import json
from collections.abc import Callable, Mapping
from http import HTTPStatus
from typing import Any

import httpx

from . import _json
from ._tracing import Tracing
from .exceptions import RefusedError, UnreachableError


class Http:
    """Can be used by many threads at once."""

    def __init__(self, url: str, token: Callable[[], str], timeout: float, tracing: Tracing) -> None:
        limits = httpx.Limits(max_connections=None, max_keepalive_connections=20)
        self._client = httpx.Client(base_url=url.rstrip("/"), timeout=timeout, limits=limits)
        self._token = token
        self._tracing = tracing

    def post(self, path: str, body: Any) -> Any:
        return self.call("POST", path, body)

    def call(self, method: str, path: str, body: Any = None, headers: Mapping[str, str] | None = None) -> Any:
        """
        Returns the JSON of the answer, or None.

        Raises UnreachableError without a real answer, and RefusedError when the answer is no.
        """
        every = {
            "Authorization": f"Bearer {self._token()}",
            "Content-Type": "application/json",
            "Accept": "application/json",
            **(headers or {}),
        }
        self._tracing.add_to(every)
        content = None if body is None else _json.encode(body)
        try:
            response = self._client.request(method, path, content=content, headers=every)
        except httpx.TransportError as e:
            raise UnreachableError(f"the orchestrator cannot be reached: {e}") from e
        return self._read(response)

    def close(self) -> None:
        self._client.close()

    @staticmethod
    def _read(response: httpx.Response) -> Any:
        if response.status_code >= HTTPStatus.INTERNAL_SERVER_ERROR:
            raise UnreachableError(f"the orchestrator answered with status {response.status_code}")
        if response.status_code >= HTTPStatus.MULTIPLE_CHOICES:
            raise _refusal(response)
        return response.json() if response.content else None


def _refusal(response: httpx.Response) -> RefusedError:
    try:
        problem = response.json()
        fields = problem.get("fields")
        message = f"{problem['message']}: {fields}" if fields else problem["message"]
        return RefusedError(response.status_code, problem["code"], message)
    except (json.JSONDecodeError, KeyError, TypeError, AttributeError):
        # from a proxy in between, or passed on from Camunda
        return RefusedError(response.status_code, None, response.text)
