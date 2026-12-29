"""Deploys charge-card.bpmn, starts one process and prints its result. Needs a token with the Operator role."""

import json
import os
import urllib.request
import uuid
from pathlib import Path

CAMUNDA = f"{os.environ['ZEEBE_ORCH_URL']}/v1/environments/default/camunda/v2"


def call(path: str, body: bytes, content_type: str) -> dict:
    headers = {
        "Authorization": f"Bearer {os.environ['ZEEBE_ORCH_TOKEN']}",
        "Content-Type": content_type,
        "Idempotency-Key": str(uuid.uuid4()),
    }
    with urllib.request.urlopen(urllib.request.Request(CAMUNDA + path, body, headers), timeout=60) as answer:
        return json.load(answer)


bpmn = Path(__file__).with_name("charge-card.bpmn").read_text()
upload = "\r\n".join(
    [
        "--form",
        'Content-Disposition: form-data; name="resources"; filename="charge-card.bpmn"',
        "Content-Type: application/xml",
        "",
        bpmn,
        "--form--",
        "",
    ]
)
call("/deployments", upload.encode(), "multipart/form-data; boundary=form")

start = {
    "processDefinitionId": "charge-card",
    "variables": {"amount": 150},
    "awaitCompletion": True,
    "requestTimeout": 30_000,
}
print(call("/process-instances", json.dumps(start).encode(), "application/json")["variables"])
