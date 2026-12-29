"""Four workers of the order process. The other two, item-reserve.js and order-confirm.scala, run inside zeebe-orch."""

import logging
import os

import httpx

from zeebe_orch import Answer, BpmnError, Job, OutcomeUnknownError, StepNotDoneError, ZeebeOrch, complete

SHOP = os.environ["SHOP_URL"]
BROKER = os.environ.get("BROKER", "redis")

logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s %(message)s")
logging.getLogger("httpx").setLevel(logging.WARNING)
client = ZeebeOrch(os.environ["ZEEBE_ORCH_URL"], os.environ["ZEEBE_ORCH_TOKEN"], {BROKER: os.environ["BROKER_URI"]}, name="order-workers")


def refused(code: str, message: str) -> BpmnError:
    """Zeebe hands an error event nothing but the variables of the error, so the code and the message go there too."""
    return BpmnError(code, message, {"errorCode": code, "errorMessage": message})


@client.worker("order-check")
def check(job: Job) -> Answer:
    items = job.variables["order"]["items"]
    if not items or any(item["quantity"] <= 0 for item in items):
        raise refused("ORDER_INVALID", "The order has no items, or a wrong number of them")
    total = sum(item["quantity"] * item["price"] for item in items)
    return complete({"orderSummary": {"total": total, "itemCount": len(items)}})


@client.worker("payment-charge")
def charge(job: Job) -> Answer:
    # done once, even when the job runs again
    receipt = job.once("charge", lambda: charge_card(job.variables["chargeRequest"], job.idempotency_key))
    return complete({"charge": {"receipt": receipt}})


def charge_card(request: dict, key: str) -> str:
    try:
        answer = httpx.post(f"{SHOP}/charge", json=request, headers={"Idempotency-Key": key}, timeout=20)
    except httpx.ConnectError as e:
        raise StepNotDoneError("the bank cannot be reached") from e
    except httpx.HTTPError as e:
        # the money may have moved, so nobody but a person can decide
        raise OutcomeUnknownError("the bank gave no answer") from e
    if answer.status_code == httpx.codes.PAYMENT_REQUIRED:
        raise refused("CARD_DECLINED", answer.json()["reason"])
    receipt: str = answer.raise_for_status().json()["receipt"]
    return receipt


@client.worker("payment-receipt")
def store_receipt(job: Job) -> None:
    # storing it twice does no harm. A busy archive uses up one try, and Zeebe offers the job again
    httpx.post(f"{SHOP}/archive", json=job.variables["receiptRequest"]).raise_for_status()


@client.worker("order-undo")
def undo(job: Job) -> None:
    job.once("undo", lambda: httpx.post(f"{SHOP}/undo", json=job.variables["undoRequest"]).raise_for_status().json())


if __name__ == "__main__":
    client.run()
