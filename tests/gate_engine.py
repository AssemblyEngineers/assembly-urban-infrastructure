"""Drive the pinned runtime against the gate's sandbox: fetch, solve, plan, apply, check, roll back.

`ae apply` and `ae rollback` are the only commands here that change a block.
"""

from contextlib import contextmanager, nullcontext
from copy import copy
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time
from urllib.parse import unquote, urlsplit

from fixture_acceptance import accept_solution
from fixture_ae import named
from fixture_capture import planned_cells, save_capture
from fixture_publication import private_site
from fixture_runtime import ROOT, sha
from fixture_world import LOCK, assembly, bindings, command, add_design, local, receipts, state
from gate_capture import DIMENSION, Capture, with_blocks

SERVER_NAME = "gate"
COMMAND_TIMEOUT_SECONDS = 1800
FETCH_TIMEOUT_SECONDS = 900
BUILD_TIMEOUT_SECONDS = 3600
# The code with which a plan says that an element has nothing to write, as one that is already built
# does. It is no error.
NOTHING_WRITTEN = "AE5007"
# The folders that hold what solving saves: the solved files and the solvers' stores.
SOLUTIONS = ("data/solved", "data/stores")
# The blocks of a design file that declare no element.
NO_ELEMENTS = frozenset({"world", "assembly", "settings"})
# A string or a comment, whose braces mean nothing, and then what opens or closes a block.
UNREAD = re.compile(r'"(?:\\.|[^"\\])*"|#[^\n]*')
BLOCKS = re.compile(r"\b([a-z_][a-z0-9_]*)\s+([a-z_][a-z0-9_]*)\s*\{|([{}])")


class GateFailure(AssertionError):
    """A step of the gate did not do what the gate needs before it can go on."""


@dataclass(frozen=True)
class Plan:
    id: str
    cells: list
    files: dict
    elements: list


@dataclass(frozen=True)
class Stopped:
    """A plan that was written and may not be applied, with what it found and would change."""

    id: str
    blocking: bool
    findings: list
    cells: list


def build_fixture(log, root=ROOT):
    """Build the components from the checkout's source and install them into the fixture site.

    A run does this itself, so that the commit its result names is the code it tested.
    """
    print("building the fixture site, log in", log, flush=True)
    with log.open("wb") as output:
        result = subprocess.run(
            [str(root / "gradlew"), "--console=plain", "fixtureSite"],
            cwd=root,
            stdout=output,
            stderr=subprocess.STDOUT,
            timeout=BUILD_TIMEOUT_SECONDS,
            check=False,
        )
    if result.returncode:
        raise GateFailure(f"`./gradlew fixtureSite` failed, see {log}")


def declared_elements(site):
    """The `(kind, name)` of each element the site's design files declare."""
    return declared_in(assembly(site))


def declared_in(folder):
    """The `(kind, name)` of each element the design files of one folder declare."""
    found = []
    for design in sorted(folder.glob("*.ae")):
        if not design.is_file():
            continue
        depth = 0
        for match in BLOCKS.finditer(UNREAD.sub('""', design.read_text(encoding="utf-8"))):
            if match[3] == "}":
                depth -= 1
                continue
            if depth == 0 and match[1] is not None and match[1] not in NO_ELEMENTS:
                found.append((match[1], match[2]))
            depth += 1
    return found


def library_elements(site):
    """The names the locked libraries declare. A plan lists them, and no case asked for them."""
    libraries = sorted((state(site) / "libraries").glob("*"))
    return {name for library in libraries for _, name in declared_in(library)}


def planned_elements(site, manifest):
    """The elements that a plan has to account for: those the designs declare and those its
    manifest lists, but for a library's."""
    declared = {name for _, name in declared_elements(site)}
    listed = {local(name) for name in manifest["elements"]}
    return sorted(declared | listed - library_elements(site))


def prepare_site(
    directory,
    designs,
    fixture=ROOT / "build/fixture",
    jar=ROOT / "build/libs/urban_infrastructure.jar",
):
    """A copy of the installed fixture site that holds these designs and no others."""
    if not jar.is_file() or not fixture.is_dir():
        raise GateFailure("No fixture site. Run `./gradlew fixtureSite` first.")
    with private_site(fixture) as source:
        shutil.copytree(source, directory)

    for design in assembly(directory).glob("*.ae"):
        if design.is_file():
            design.unlink()
    for kind in ("registry", "snapshots", "plans"):
        shutil.rmtree(state(directory) / kind, ignore_errors=True)
    for design in designs:
        add_design(directory, design)

    components = json.loads((directory / LOCK).read_text())["components"]
    if components["urban_infrastructure"] != "sha256:" + sha(jar.read_bytes()):
        raise GateFailure("The fixture site is stale. Run `./gradlew fixtureSite` again.")
    return components


def told_findings(findings):
    """The `(code, element, message)` of each finding of a plan, but for those that only say that
    an element has nothing to write."""
    return [
        (one["code"], one.get("name"), one["message"])
        for one in findings
        if one["code"] != NOTHING_WRITTEN
    ]


def file_name(uri):
    """The name of the file a URI of an offer gives."""
    return Path(unquote(urlsplit(uri).path)).name


def accept_offer(site, result):
    """Accept what one solve offers: its solved file, and the store files beside it."""
    if result["outcome"] != "done":
        raise GateFailure(f"A solve did not finish: {json.dumps(result['report'])}")
    offered = [
        change
        for change in result["edit"]["documentChanges"]
        if change["kind"] == "solvedFile"
    ]
    names = [file_name(change["newUri"]).split(".") for change in offered]
    members = tuple(member for _, member in names)
    # Several elements can share a design file, and the offer says which declares this one.
    design = file_name(offered[0]["designUri"])
    accept_solution(site, result, names[0][0], members, design)


@contextmanager
def deleted_design(site, design):
    """The site without one design file and without the solved files of the elements that it alone
    declares, which the Engine refuses for no element. The design comes back, and every solution
    file is as it was: what is solved meanwhile is dropped."""
    declared = {name for _, name in declared_elements(site)}
    designs, table = assembly(site), bindings(site)
    bound = table.read_bytes() if table.exists() else None
    with tempfile.TemporaryDirectory(dir=site.parent) as folder:
        aside = Path(folder)
        for one in SOLUTIONS:
            if (designs / one).is_dir():
                shutil.copytree(designs / one, aside / one)
        (designs / design).rename(aside / design)
        try:
            for name in declared - {name for _, name in declared_elements(site)}:
                for solved in (designs / "data/solved").glob(name + ".*"):
                    solved.unlink()
            yield
        finally:
            (aside / design).rename(designs / design)
            for one in SOLUTIONS:
                shutil.rmtree(designs / one, ignore_errors=True)
                if (aside / one).is_dir():
                    (aside / one).rename(designs / one)
            if bound is None:
                table.unlink(missing_ok=True)
            else:
                table.write_bytes(bound)


class Session:
    """One run's site, against the one server its `servers.json` names."""

    def __init__(self, runtime, directory, servers, chunk_box):
        self.ae = runtime / "ae"
        self.site = (directory / "site").resolve()
        self.captures = directory / "captures"
        self.target = ("--servers", str(servers), "--server", SERVER_NAME)
        self.chunk_box = chunk_box
        self.registry = None
        self.registry_file = None
        self.snapshots = {}

    def run(self, *arguments):
        """The exit status and the event that ends the command's stream, whatever they are."""
        result = subprocess.run(
            [str(self.ae), "--json", *command(arguments)],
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
        event = named(json.loads(result.stdout.splitlines()[-1]))
        return {"exit": result.returncode, **event}

    def finished(self, *arguments):
        event = self.run(*arguments)
        if event["event"] != "finished":
            raise GateFailure(f"ae {arguments[0]} did not finish: {json.dumps(event)}")
        return event

    def fetch_registry(self):
        path = Path(self.finished("fetch", "registry", *self.target)["path"])
        self.registry = path.stem
        self.registry_file = self.site / path

    def blocks(self):
        """What the registry says of each block."""
        return json.loads(self.registry_file.read_bytes())["blocks"]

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
        """Plan against a named capture, solving first whatever has no current solution."""
        inputs = self.selectors(snapshot)
        self.solve(inputs)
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
        elements = planned_elements(self.site, manifest)
        return Plan(event["plan_id"], planned_cells(directory), files, elements)

    def fresh_plan(self, snapshot, designs, undisturbed=nullcontext):
        """The plan of these designs over a named capture in a site where nothing was solved or
        built, so what they come to on that ground. The site is removed inside `undisturbed`."""
        directory = Path(tempfile.mkdtemp(dir=self.site.parent))
        try:
            prepare_site(directory / "site", designs)
            other = copy(self)
            other.site = (directory / "site").resolve()
            for kind, name in (("registry", self.registry), ("snapshots", self.snapshots[snapshot])):
                kept = state(other.site) / kind
                kept.mkdir(parents=True)
                shutil.copyfile(state(self.site) / kind / f"{name}.json", kept / f"{name}.json")
            return other.plan(snapshot)
        finally:
            with undisturbed():
                shutil.rmtree(directory)

    def solve(self, inputs):
        """Solve whatever has no current solution and accept each one, as an editor would."""
        for result in self.finished("solve", "--stale", *inputs)["review"]:
            self.accept(result)

    def accept(self, result):
        accept_offer(self.site, result)

    def stopped_plan(self, snapshot):
        """Solve and plan against a named capture, for a plan that may be blocked."""
        self.solve(self.selectors(snapshot))
        return self.unsolved_plan(snapshot)

    def placed(self, name, snapshot, contents):
        """Name a copy of a capture that holds these contents at their positions, and return it."""
        directory = state(self.site) / "snapshots"
        read = json.loads((directory / (self.snapshots[snapshot] + ".json")).read_bytes())
        changed = with_blocks(read, contents)
        self.snapshots[name] = save_capture(directory, changed)
        return Capture(changed)

    def unsolved_plan(self, snapshot):
        """Plan against a named capture with the solutions as they are. One that is refused
        outright, as over a stale answer, has no plan to apply."""
        event = self.run("plan", *self.selectors(snapshot))
        if event["event"] == "refused":
            return Stopped(None, True, event["findings"], [])
        if event["event"] != "finished":
            raise GateFailure(f"ae plan did not finish: {json.dumps(event)}")
        directory = self.site / event["path"]
        manifest = json.loads((directory / "manifest.json").read_bytes())
        return Stopped(
            event["plan_id"], manifest["blocking"], event["findings"], planned_cells(directory)
        )

    def apply(self, plan_id):
        return self.run("apply", plan_id, *self.target)

    def check(self, receipt_id, snapshot):
        return self.run("check", receipt_id, "--snapshot", self.snapshots[snapshot])

    def rollback(self, receipt_id):
        return self.run("rollback", receipt_id, *self.target)

    def outstanding(self):
        """The apply receipts that may still have blocks in the world, newest first."""
        found = []
        for path in (receipts(self.site)).glob("*/receipt.json"):
            receipt = json.loads(path.read_bytes())
            if receipt["kind"] == "apply" and receipt["state"] in ("prepared", "done"):
                found.append(receipt["receipt_id"])
        return sorted(found, reverse=True)
