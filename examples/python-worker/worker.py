"""Serves the job type "charge-card"."""

import os

from zeebe_orch import Answer, BpmnError, Job, ZeebeOrch, complete

orchestrator = ZeebeOrch(
    os.environ["ZEEBE_ORCH_URL"],
    os.environ["ZEEBE_ORCH_TOKEN"],
    {"redis": os.environ["REDIS_URI"]},
    name="payments",
)


@orchestrator.worker("charge-card", concurrency=4)
def charge(job: Job) -> Answer:
    amount = job.variables["amount"]
    if amount <= 0:
        raise BpmnError("INVALID_AMOUNT")
    # done once, even when the job is run again. The bank gets the same key every time
    receipt = job.once("charge", lambda: charge_card(job.idempotency_key, amount))
    return complete({"receipt": receipt})


def charge_card(idempotency_key: str, amount: int) -> str:
    """Stands for the call to the bank."""
    return f"receipt-{idempotency_key}-{amount}"


if __name__ == "__main__":
    orchestrator.run()
