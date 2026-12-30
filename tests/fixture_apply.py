"""`ae apply` against a sync mod that writes whatever it is sent, for the cases that need a site's
receipts and ownership index: a solver is only told who built a block once an apply has said so.
"""

import hashlib
import json
import threading
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

from fixture_ae import run
from fixture_capture import canonical

SERVER = "sandbox"
# The answer of a mod to `GET /v1/info`, with the dimension that these sites are in.
INFO = (
    b'{"dimensions":[{"height":384,"id":"minecraft:overworld","min_y":-64}],"game":"1.20.1",'
    b'"mod":"0.2.0","protection_version":3,"protocol":"0.2.0",'
    b'"scratch_box":{"dimension":"minecraft:overworld","max":[-29001,319,-29001],'
    b'"min":[-30000,-64,-30000]},'
    b'"settings":{"backup_schedule":"daily at 04:00",'
    b'"forceloaded":{"minecraft:overworld":[[0,0],[1,0],[0,1]]},"random_tick_speed":3,'
    b'"saving":true,"tile_drops":true,"transaction_item_drops":false},"tick":1728000}'
)


def cut(snapshot, query):
    """The stored capture cut to the chunks asked for, since the Engine takes no other box."""
    box = {name: int(query[name][0]) for name in ("cx", "cz", "count_x", "count_z")}
    capture = json.loads(snapshot.read_bytes())
    capture["box"] = box
    capture["chunks"] = [
        chunk
        for chunk in capture["chunks"]
        if box["cx"] <= chunk["chunk"][0] < box["cx"] + box["count_x"]
        and box["cz"] <= chunk["chunk"][1] < box["cz"] + box["count_z"]
    ]
    return canonical(capture)


class Mod(BaseHTTPRequestHandler):
    """Answers a transaction as done with every cell written, under the key of its receipt."""

    def log_message(self, *_args):
        pass

    def answer(self, status, body):
        self.send_response(status)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlsplit(self.path)
        if url.path == "/v1/info":
            self.answer(200, INFO)
        elif url.path == "/v1/registry":
            self.answer(200, self.server.registry.read_bytes())
        elif url.path == "/v1/snapshot":
            self.answer(200, cut(self.server.snapshot, parse_qs(url.query)))
        else:
            self.answer(404, b"")

    def do_PUT(self):
        self.answer(200, self.rfile.read(int(self.headers["Content-Length"])))

    def do_POST(self):
        sent = self.rfile.read(int(self.headers["Content-Length"]))
        asked = json.loads(sent)
        batch = [cell for unit in asked["units"] for cell in unit]
        self.server.cells.extend(batch)
        cells = len(batch)
        key = asked["key"]
        done = {
            "cells": cells,
            "finished_tick": 1728003,
            "id": "tx-" + hashlib.sha256(key.encode()).hexdigest(),
            "key": key,
            "request": "sha256:" + hashlib.sha256(sent).hexdigest(),
            "state": "done",
            "written": cells,
        }
        self.answer(202, json.dumps(done, separators=(",", ":"), sort_keys=True).encode())


class CutOff(Mod):
    """Takes the transaction and closes the connection without an answer."""

    def do_POST(self):
        self.rfile.read(int(self.headers["Content-Length"]))
        self.connection.close()


@contextmanager
def scripted_mod(handler=Mod):
    server = ThreadingHTTPServer(("127.0.0.1", 0), handler)
    server.cells = []
    thread = threading.Thread(target=server.serve_forever)
    thread.start()
    try:
        yield server
    finally:
        server.shutdown()
        thread.join()
        server.server_close()


def apply(case, plan_id):
    """Apply a plan of the site of a `Cased` and return its receipt ID. The capture is not changed."""
    return transact(case, "apply", plan_id)[0]["receipt_id"]


def apply_cut_off(case, plan_id):
    """Apply a plan of the site over a connection that is lost once the transaction is sent, which
    leaves the receipt of the apply open."""
    event = transact(case, "apply", plan_id, CutOff, expect=4)[0]
    assert event["event"] == "failed" and event["fault"]["kind"] == "io", event


def rollback(case, receipt):
    """Roll back the apply receipt against the scripted mod and give the cells it was sent."""
    return transact(case, "rollback", receipt)[1]


def transact(case, command, identifier, handler=Mod, expect=0):
    """Send the transaction to the mod, returning the last event of the command and the cells."""
    site = case.site.resolve()
    with scripted_mod(handler) as mod:
        mod.registry = site / ".ae/registry" / (case.inputs[1] + ".json")
        mod.snapshot = site / ".ae/snapshots" / (case.inputs[3] + ".json")
        servers = {
            SERVER: {
                "key": "sandbox-key",
                "port": mod.server_address[1],
                "sandbox": True,
                "sites": [str(site)],
            }
        }
        (site / "servers.json").write_text(json.dumps(servers))
        args = (command, identifier, "--server", SERVER, "--servers", "servers.json")
        event = run(case.ae, site, *args, expect=expect)[-1]
        assert expect or event["event"] == "finished", event
        return event, mod.cells
