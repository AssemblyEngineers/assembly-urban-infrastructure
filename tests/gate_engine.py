"""Drive the pinned runtime against the gate's sandbox: fetch, solve, plan, apply, check, roll back.

`ae apply` and `ae rollback` are the only commands here that change a block.
"""

from dataclasses import dataclass
import json
import os
from pathlib import Path
import shutil
import subprocess
import time
from urllib.parse import unquote, urlsplit

from fixture_acceptance import accept_solution
from fixture_capture import planned_cells
from fixture_publication import private_site
from fixture_runtime import ROOT, sha
from gate_capture import DIMENSION, Capture

SERVER_NAME = "gate"
COMMAND_TIMEOUT_SECONDS = 1800
FETCH_TIMEOUT_SECONDS = 900


class GateFailure(AssertionError):
    """A step of the gate did not do what the gate needs before it can go on."""


@dataclass(frozen=True)
class Plan:
    id: str
    cells: list
    files: dict


def prepare_site(directory, designs, fixture=ROOT / "build/fixture"):
    """A copy of the installed fixture site that holds these designs and no others."""
    jar = ROOT / "build/libs/urban_infrastructure.jar"
    if not jar.is_file() or not fixture.is_dir():
        raise GateFailure("No fixture site. Run `./gradlew fixtureSite` first.")
    with private_site(fixture) as source:
        shutil.copytree(source, directory)

    for design in directory.glob("*.ae"):
        if design.is_file():
            design.unlink()
    for state in ("registry", "snapshots", "plans"):
        shutil.rmtree(directory / ".ae" / state, ignore_errors=True)
    for design in designs:
        shutil.copyfile(design, directory / design.name)

    components = json.loads((directory / "ae.lock").read_text())["components"]
    if components["urban_infrastructure"] != "sha256:" + sha(jar.read_bytes()):
        raise GateFailure("The fixture site is stale. Run `./gradlew fixtureSite` again.")
    return components


class Session:
    """One run's site, against the one server its `servers.json` names."""

    def __init__(self, runtime, directory, servers, chunk_box):
        self.ae = runtime / "ae"
        self.site = (directory / "site").resolve()
        self.captures = directory / "captures"
        self.target = ("--servers", str(servers), "--server", SERVER_NAME)
        self.chunk_box = chunk_box
        self.registry = None
        self.snapshots = {}

    def run(self, *arguments):
        """The exit status and the event that ends the command's stream, whatever they are."""
        result = subprocess.run(
            [str(self.ae), "--json", *arguments],
            cwd=self.site,
            env={"AE_PLAN_MAX_HEAP": "2g", **os.environ},
            capture_output=True,
            text=True,
            timeout=COMMAND_TIMEOUT_SECONDS,
            check=False,
            start_new_session=True,
        )
        if not result.stdout.strip():
            raise GateFailure(f"ae {arguments[0]} gave no events: {result.stderr}")
        event = json.loads(result.stdout.splitlines()[-1])
        return {"exit": result.returncode, **event}

    def finished(self, *arguments):
        event = self.run(*arguments)
        if event["event"] != "finished":
            raise GateFailure(f"ae {arguments[0]} did not finish: {json.dumps(event)}")
        return event

    def fetch_registry(self):
        self.registry = Path(self.finished("fetch", "registry", *self.target)["path"]).stem

    def capture(self, name):
        """Fetch the capture's chunks once every one is readable, and keep a copy as evidence."""
        box = self.chunk_box
        arguments = (
            "fetch",
            "snapshot",
            *self.target,
            "--dimension",
            DIMENSION,
            "--cx",
            str(box["cx"]),
            "--cz",
            str(box["cz"]),
            "--count-x",
            str(box["count_x"]),
            "--count-z",
            str(box["count_z"]),
        )
        deadline = time.monotonic() + FETCH_TIMEOUT_SECONDS
        while True:
            path = self.site / self.finished(*arguments)["path"]
            snapshot = json.loads(path.read_bytes())
            waiting = [one["chunk"] for one in snapshot["chunks"] if one["status"] != "ok"]
            if not waiting:
                break
            if time.monotonic() > deadline:
                raise TimeoutError(f"Chunks never became readable: {waiting}")
            time.sleep(5)

        self.captures.mkdir(exist_ok=True)
        shutil.copyfile(path, self.captures / (name + ".json"))
        self.snapshots[name] = path.stem
        return Capture(snapshot)

    def selectors(self, snapshot):
        return ("--registry", self.registry, "--snapshot", self.snapshots[snapshot])

    def plan(self, snapshot):
        """Plan against a named capture, solving first whatever the plan is waiting for."""
        inputs = self.selectors(snapshot)
        event = self.run("plan", *inputs)
        if event["event"] == "refused" and event.get("reason") == "needs_solve":
            self.solve_stale(inputs)
            event = self.run("plan", *inputs)
        if event["event"] != "finished":
            raise GateFailure(f"ae plan did not finish: {json.dumps(event)}")

        directory = self.site / event["path"]
        manifest = json.loads((directory / "manifest.json").read_bytes())
        if manifest["blocking"]:
            raise GateFailure(f"The plan is blocked: {json.dumps(event['findings'])}")
        files = {
            path.relative_to(directory).as_posix(): sha(path.read_bytes())
            for path in sorted(directory.rglob("*"))
            if path.is_file()
        }
        return Plan(event["plan_id"], planned_cells(directory), files)

    def solve_stale(self, inputs):
        """Solve every pending element and accept each solution, as an editor would.

        A solved file is named `<element>.<member>`, and its element's design must be
        `<element>.ae`.
        """
        for result in self.finished("solve", "--stale", *inputs)["review"]:
            (change,) = result["edit"]["documentChanges"]
            element, member = Path(unquote(urlsplit(change["newUri"]).path)).name.split(".")
            accept_solution(self.site, result, element, member)

    def apply(self, plan_id):
        return self.run("apply", plan_id, *self.target)

    def check(self, receipt_id, snapshot):
        return self.run("check", receipt_id, "--snapshot", self.snapshots[snapshot])

    def rollback(self, receipt_id):
        return self.run("rollback", receipt_id, *self.target)

    def outstanding(self):
        """The apply receipts that may still have blocks in the world, newest first."""
        found = []
        for path in (self.site / "receipts").glob("*/receipt.json"):
            receipt = json.loads(path.read_bytes())
            if receipt["kind"] == "apply" and receipt["state"] in ("prepared", "done"):
                found.append(receipt["receipt_id"])
        return sorted(found, reverse=True)
