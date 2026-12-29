"""Runs the order process on the local stack (make dev) and checks how each kind of order ends. Needs Python 3.11 and Docker, no libraries.

python run.py            every case, then 30 orders at once
python run.py --many 200 more orders at once
"""

import argparse
import base64
import contextlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import shop

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
SETTINGS = dict(re.findall(r"^([A-Z_]+)=(.*)$", (ROOT / "deploy/compose/.env").read_text(), re.M))
ORCHESTRATOR = "http://localhost:28080"
CAMUNDA = "/v1/environments/default/camunda/v2"
SCOPE = {"environment": "default", "tenantId": "<default>"}
OUTAGE_SECONDS = 90
# what just happened in Zeebe can be found a little later
SEARCH_DELAY_SECONDS = 5
IMAGE = "zeebe-orch-example-order"
CONTAINER = "zeebe-orch-example-order-worker"
MANAGED = {
    "item-reserve": ("JAVASCRIPT", {"sourceCode": (HERE / "item-reserve.js").read_text(), "libraries": {"date-fns": "4.1.0"}}),
    "order-confirm": ("SCALA", {"sourceCode": (HERE / "order-confirm.scala").read_text()}),
}
TYPES = ("order-check", "item-reserve", "payment-charge", "payment-receipt", "order-confirm", "order-undo")


class Failed(Exception):
    pass


class Unreachable(Exception):
    pass


class OutcomeUnknown(Failed):
    """The orchestrator sent a command to Camunda and got no answer. It doesn't send it a second time."""


def api(path, body=None, method=None, content_type="application/json"):
    """Repeats a call that got no answer. The key makes sure that a repeated command is not carried out twice."""
    key = str(uuid.uuid4())
    end = time.monotonic() + OUTAGE_SECONDS
    while True:
        try:
            return call(path, body, method, content_type, key)
        except Unreachable as e:
            if time.monotonic() > end:
                raise Failed(str(e)) from None
            time.sleep(1)


def call(path, body, method, content_type, key):
    data = body if body is None or isinstance(body, bytes) else json.dumps(body).encode()
    request = urllib.request.Request(ORCHESTRATOR + path, data, method=method or ("GET" if data is None else "POST"))
    person = f"{SETTINGS['FIRST_ADMIN_USERNAME']}:{SETTINGS['FIRST_ADMIN_PASSWORD']}"
    request.add_header("Authorization", f"Basic {base64.b64encode(person.encode()).decode()}")
    request.add_header("Content-Type", content_type)
    request.add_header("Idempotency-Key", key)
    try:
        with urllib.request.urlopen(request, timeout=30) as answer:
            text = answer.read()
            return json.loads(text) if text else None
    except urllib.error.HTTPError as e:
        reason = e.read().decode()[:400]
        kind = OutcomeUnknown if "OUTCOME_UNKNOWN" in reason else Unreachable if e.code in (502, 503, 504) else Failed
        raise kind(f"{request.method} {path}: {e.code} {reason}") from None
    except OSError as e:
        raise Unreachable(f"{request.method} {path}: {e}") from None


def until(what, seconds, attempt):
    """Asks again until there is an answer, and returns it."""
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        if found := attempt():
            return found
        time.sleep(0.3)
    raise Failed(f"{what}: nothing within {seconds} s")


def say(text):
    print(f"ok   {text}", flush=True)


# ---- preparing


def deploy_processes():
    parts = []
    for name in ("payment.bpmn", "order.bpmn"):
        parts += ["--form", f'Content-Disposition: form-data; name="resources"; filename="{name}"', "Content-Type: application/xml", "", (HERE / name).read_text()]
    api(f"{CAMUNDA}/deployments", "\r\n".join([*parts, "--form--", ""]).encode(), content_type="multipart/form-data; boundary=form")


def deploy_worker(job_type):
    language, version = MANAGED[job_type]
    known = [worker["id"] for worker in api("/v1/managed-workers") if worker["name"] == job_type]
    worker = known[0] if known else api("/v1/managed-workers", {**SCOPE, "name": job_type, "jobType": job_type, "language": language})["id"]
    address = f"/v1/managed-workers/versions/{api(f'/v1/managed-workers/{worker}/versions', version)['id']}"
    built = until(f"the build of {job_type}", 120, lambda: (seen := api(address))["buildStatus"] in ("READY", "FAILED") and seen)
    if built["buildStatus"] == "FAILED":
        raise Failed(f"{job_type} was not built: {built['buildLog']}")
    api(f"{address}/deploy", {"weightBp": 10_000})
    until(f"a runtime for {job_type}", 30, lambda: ((api(address).get("pool") or {}).get("workers") or 0) > 0)


def start_worker(shop_url):
    subprocess.run(["docker", "build", "-q", "-t", IMAGE, "--build-context", f"example={HERE}", "-f", HERE / "Dockerfile", ROOT / "clients/python"], check=True, stdout=subprocess.DEVNULL)
    token = api("/v1/tokens", {"name": f"order-{uuid.uuid4().hex[:8]}", "grants": [{"role": "WORKER"}]})["token"]
    environment = {"SHOP_URL": shop_url, "ZEEBE_ORCH_URL": ORCHESTRATOR, "ZEEBE_ORCH_TOKEN": token, "BROKER_URI": f"redis://:{SETTINGS['REDIS_PASSWORD']}@localhost:26379"}
    stop_worker()
    names = [part for name in environment for part in ("-e", name)]
    subprocess.run(["docker", "run", "-d", "--name", CONTAINER, "--network", "host", *names, IMAGE], check=True, stdout=subprocess.DEVNULL, env={**os.environ, **environment})
    until("the Python workers", 40, lambda: {"order-check", "payment-charge", "payment-receipt", "order-undo"} <= {pool["jobType"] for pool in api("/v1/pools") if pool["available"]})


def stop_worker():
    subprocess.run(["docker", "rm", "-f", CONTAINER], check=False, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


# ---- one order


class Order:
    def __init__(self, items=((1, 20), (2, 15), (3, 5)), card="visa", customer="Anna"):
        self.id = f"o-{uuid.uuid4().hex[:10]}"
        request = {"orderId": self.id, "customer": customer, "cardToken": card, "items": [{"sku": f"item-{number}", "quantity": quantity, "price": price} for number, (quantity, price) in enumerate(items, 1)]}
        self.instance = self.start({"processDefinitionId": "order-fulfilment", "businessId": self.id, "variables": {"orderRequest": request}})

    def start(self, order):
        try:
            return api(f"{CAMUNDA}/process-instances", order)["processInstanceKey"]
        except OutcomeUnknown:
            time.sleep(SEARCH_DELAY_SECONDS)
            found = api(f"{CAMUNDA}/process-instances/search", {"filter": {"businessId": self.id}})["items"]
            return found[0]["processInstanceKey"] if found else self.start(order)

    def elements(self, state):
        found = api(f"{CAMUNDA}/element-instances/search", {"filter": {"processInstanceKey": self.instance, "state": state}, "page": {"limit": 100}})["items"]
        return [element["elementId"] for element in found]

    def approve(self, approved):
        task = until("the approval", 30, lambda: api(f"{CAMUNDA}/user-tasks/search", {"filter": {"processInstanceKey": self.instance, "state": "CREATED"}})["items"])[0]
        api(f"{CAMUNDA}/user-tasks/{task['userTaskKey']}/completion", {"variables": {"approved": approved}})

    def deliver(self):
        message = {"name": "order-delivered", "correlationKey": self.id, "messageId": self.id, "timeToLive": 600_000}
        try:
            api(f"{CAMUNDA}/messages/publication", message)
        except OutcomeUnknown:
            # Zeebe refuses a second message with the same id, so repeating this is safe
            with contextlib.suppress(Failed):
                api(f"{CAMUNDA}/messages/publication", message)

    def end(self, seconds=60):
        """Waits for the end and returns it with the response."""
        until(f"the end of {self.id}", seconds, lambda: api(f"{CAMUNDA}/process-instances/search", {"filter": {"processInstanceKey": self.instance, "state": "COMPLETED"}})["items"])
        ends = [element for element in until("the end event", 10, lambda: self.elements("COMPLETED")) if element.startswith("End_")]
        found = api(f"{CAMUNDA}/variables/search?truncateValues=false", {"filter": {"processInstanceKey": self.instance, "name": "orderResponse"}})["items"]
        return ends[0], json.loads(found[0]["value"])


def expect(what, wanted, found):
    if wanted != found:
        raise Failed(f"{what}: {found} instead of {wanted}")


# ---- the cases


def small_order(calls):
    order = Order()
    order.deliver()
    end, response = order.end()
    expect("the end", ("End_Order_Delivered", "OK"), (end, response["code"]))
    expect("the reservations", ["item-1", "item-2", "item-3"], [reservation["sku"] for reservation in response["data"]["reservations"]])
    expect("the charges", 1, calls["charge"][order.id])
    expect("the tries to store the receipt", 2, calls["archive"][order.id])
    say(f"a small order arrives, with one charge and a second try for the busy archive: {response['data']['letter']}")


def large_order(calls):
    order = Order(items=((2, 900),))
    order.approve(True)
    order.deliver()
    end, _ = order.end()
    expect("the end", ("End_Order_Delivered", 1), (end, calls["charge"][order.id]))
    say("a large order waits for a person and goes on after the approval")


def rejected_order(calls):
    order = Order(items=((2, 900),))
    order.approve(False)
    expect("the end", ("End_Order_Rejected", "REJECTED"), (lambda end, response: (end, response["code"]))(*order.end()))
    expect("the charges", 0, calls["charge"][order.id])
    say("a rejected order is never charged")


def wrong_order(calls):
    order = Order(items=())
    expect("the end", ("End_Order_Invalid", "ORDER_INVALID"), (lambda end, response: (end, response["code"]))(*order.end()))
    say("an order without items ends in its error event")


def declined_card(calls):
    order = Order(card="declined")
    expect("the end", ("End_Order_Undone", "CARD_DECLINED"), (lambda end, response: (end, response["code"]))(*order.end()))
    expect("the calls to undo it", 1, calls["undo"][order.id])
    say("a declined card ends the called process in its error event, and the order is undone")


def out_of_stock(calls):
    order = Order(items=((1, 10), (500, 1), (2, 5)))
    expect("the end", ("End_Order_Undone", "OUT_OF_STOCK"), (lambda end, response: (end, response["code"]))(*order.end()))
    expect("charges and undoing", (1, 1), (calls["charge"][order.id], calls["undo"][order.id]))
    say("one missing item stops the other reservations, and the paid order is undone")


def many_orders(calls, count):
    began = time.monotonic()
    with ThreadPoolExecutor(16) as pool:
        orders = list(pool.map(lambda _: Order(items=((1, 9),) * 5), range(count)))
        list(pool.map(Order.deliver, orders))
        ends = Counter(end for end, _ in pool.map(lambda order: order.end(60 + count), orders))
    expect("the ends", Counter({"End_Order_Delivered": count}), ends)
    expect("the charges for each order", {1}, {calls["charge"][order.id] for order in orders})
    say(f"{count} orders at once, with {count * 10} jobs, finish in {time.monotonic() - began:.0f} s, and each card is charged once")


def check_leftovers():
    states = {state: sum(api(f"/v1/dispatches?jobType={job_type}&state={state}&pageSize=1")["totalElements"] for job_type in TYPES) for state in ("HELD", "QUARANTINED", "LOST")}
    expect("jobs left over", {"HELD": 0, "QUARANTINED": 0, "LOST": 0}, states)
    say("no job is held, lost or in quarantine")


def main():
    arguments = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    arguments.add_argument("--many", type=int, default=30, help="orders at once in the last case")
    options = arguments.parse_args()
    outside, server = shop.serve()
    try:
        deploy_processes()
        with ThreadPoolExecutor() as pool:
            list(pool.map(deploy_worker, MANAGED))
        start_worker(f"http://127.0.0.1:{server.server_port}")
        say("two processes, a JavaScript worker, a Scala worker and four Python workers are ready")
        for case in (small_order, large_order, rejected_order, wrong_order, declined_card, out_of_stock):
            case(outside.calls)
        many_orders(outside.calls, options.many)
        check_leftovers()
    finally:
        stop_worker()
        server.shutdown()


if __name__ == "__main__":
    try:
        main()
    except (Failed, subprocess.CalledProcessError, OSError) as failure:
        sys.exit(f"FAIL {failure}")
