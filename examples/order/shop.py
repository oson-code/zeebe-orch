"""Stands for the systems outside: a bank, an archive and the shop. It counts what really arrives, so that a repeated charge can't go unnoticed."""

import json
import os
import threading
from collections import Counter
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Shop:
    def __init__(self) -> None:
        self.lock = threading.Lock()
        self.calls: dict[str, Counter[str]] = {what: Counter() for what in ("charge", "archive", "undo")}

    def answer(self, what: str, order: dict) -> tuple[int, dict]:
        with self.lock:
            self.calls[what][order["orderId"]] += 1
            times = self.calls[what][order["orderId"]]
        return getattr(self, what)(order, times)

    def charge(self, order: dict, times: int) -> tuple[int, dict]:
        if order["cardToken"] == "declined":
            return 402, {"reason": "the card has no money"}
        return 200, {"receipt": f"receipt-{order['orderId']}-{times}"}

    def archive(self, order: dict, times: int) -> tuple[int, dict]:
        # busy at the first try, as real systems are at times
        return (503, {"reason": "busy"}) if times == 1 else (200, {})

    def undo(self, order: dict, times: int) -> tuple[int, dict]:
        return 200, {}


def handler(shop: Shop) -> type[BaseHTTPRequestHandler]:
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self) -> None:
            order = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            self.reply(*shop.answer(self.path.strip("/"), order))

        def do_GET(self) -> None:
            self.reply(200, shop.calls)

        def reply(self, status: int, body: dict) -> None:
            content = json.dumps(body).encode()
            self.send_response(status)
            self.send_header("Content-Length", str(len(content)))
            self.end_headers()
            self.wfile.write(content)

        def log_message(self, *_: object) -> None:
            pass

    return Handler


def serve(port: int = 0) -> tuple[Shop, ThreadingHTTPServer]:
    """Starts it in the background."""
    shop = Shop()
    server = ThreadingHTTPServer(("127.0.0.1", port), handler(shop))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return shop, server


if __name__ == "__main__":
    _, running = serve(int(os.environ.get("SHOP_PORT", "8085")))
    print(f"the shop listens on http://127.0.0.1:{running.server_port}", flush=True)
    threading.Event().wait()
