"""Camunda's REST API, reached through the orchestrator."""

from collections.abc import Mapping
from typing import Any

from ._http import Http


class CamundaApi:
    """
    Paths and bodies are those of Camunda's own documentation, without /v2: /process-instances, /messages/publication and so on.
    The orchestrator adds the credentials.

    Refused calls raise RefusedError, whose text is Camunda's answer.
    """

    def __init__(self, http: Http, prefix: str, tenant_id: str | None = None) -> None:
        self._http = http
        self._prefix = prefix
        self._headers = {} if tenant_id is None else {"X-Tenant-Id": tenant_id}

    def get(self, path: str) -> Any:
        """Reads something. The path can have a query."""
        return self._http.call("GET", f"{self._prefix}{path}", headers=self._headers)

    def search(self, path: str, query: Mapping[str, Any] | None = None) -> Any:
        """Searches, for example search("/process-instances/search", {"filter": {...}})."""
        return self._http.call("POST", f"{self._prefix}{path}", query or {}, self._headers)

    def command(self, method: str, path: str, body: Any = None, *, idempotency_key: str) -> Any:
        """
        Changes something, at most once per key: when the answer got lost, the same call with the same key returns the first
        answer instead of doing it again.

        idempotency_key: names this command, for example f"{job.idempotency_key}:refund".
        """
        return self._http.call(method, f"{self._prefix}{path}", body, {**self._headers, "Idempotency-Key": idempotency_key})
