"""The golden results of the built-in types, and what an edit of one type or one kit makes stale.

`planTest` solves and plans every case of `type_cases`, one file to a case in `tests/type-goldens`,
and compares them byte for byte. `./gradlew writeTypeGoldens` writes the files and the designs of
the gate case `types` again.

A golden file holds the blocks of one structure as layers from the lowest, with x and z counted
from the ground the structure has to itself, the places of its slots and what its solver said. It
holds nothing that changes with the Engine or with a component's digest.
"""

import json
from pathlib import Path
import shutil
import string
import struct
import sys
import zipfile

from fixture_acceptance import STRUCTURE_FILES, accept_solution, solved_payload
from fixture_ae import run, solve_stale
from fixture_capture import planned_cells, save_capture
from fixture_publication import private_site
from fixture_road import ROAD_FILES
from fixture_runtime import ROOT, validate_runtime
from fixture_world import LOCK, assembly, place, state
import shipped_kits
import type_cases

GOLDENS = ROOT / "tests/type-goldens"
# A whole site takes far longer than the small ones of the other checks.
TIMEOUT = 1800
# One character stands for one block in a layer.
MARKS = string.ascii_letters + string.digits + "!#$%&'()*+,-/:;<=>?@[]^_`{}~"
FACINGS = ("north", "east", "south", "west")
# Each edit makes one change to a file of the component's library: its path, the text to replace
# and the text in its place, and which cases then have to be solved again.
LIBRARY = "META-INF/assembly/library/"
EDITS = (
    ("bridges.ae", "{ part = pier every = 8 footing = footing }",
     "{ part = pier every = 9 footing = footing }", lambda case: case.type == "std_piers"),
    ("walls.ae", "  part = wall\n  batter = 1/8\n", "  part = wall\n  batter = 1/4\n",
     lambda case: case.type == "std_retaining"),
    ("tunnels.ae", "tunnel_type std_bored {\n  method = bored\n  clear_height = 7\n",
     "tunnel_type std_bored {\n  method = bored\n  clear_height = 8\n",
     lambda case: case.type == "std_bored"),
    # One cell of the grid of one section of one kit.
    ("data/kits/plain_stone.aekit", '    "p...p",\n    "cdddc"\n', '    "p...p",\n    "cdcdc"\n',
     lambda case: case.kit == "plain_stone"),
)
# The case that is solved and planned twice.
REPEATED = "std_suspension_curved_plain_stone"


def prepare(site, found, extra=""):
    """Put the cases in an installed site, with `extra` design text, and give the plan's inputs."""
    for design in assembly(site).glob("*.ae"):
        if design.is_file():
            design.unlink()
    shutil.rmtree(assembly(site) / "data/solved", ignore_errors=True)
    files = type_cases.files(found)
    files["types.ae"] += extra
    for name, text in files.items():
        place(site, name, text)
    registry = save_capture(state(site) / "registry", type_cases.registry())
    snapshot = save_capture(state(site) / "snapshots", type_cases.world())
    return ("--registry", registry, "--snapshot", snapshot)


def solve(ae, site, inputs):
    """Solve what is stale, accept each answer and give what each solver said, by element."""
    # Bridges, walls and weirs are solved the shared way, which writes a formation too.
    kinds = ("bridge", "wall", "weir")
    shared = {case.name for case in type_cases.cases() if case.shape.kind in kinds}
    said = {}
    for name, result in solve_stale(ae, site, inputs, timeout=TIMEOUT).items():
        assert result["outcome"] == "done" and result["refused"] is None, (name, result)
        if name.endswith("_road"):
            members = ROAD_FILES
        else:
            members = STRUCTURE_FILES if name in shared else "solved"
        accept_solution(site, result, name, members, "types.ae")
        said[name] = result["report"]["summary"]
    return said


def plan(ae, site, inputs):
    """Plan with no finding, and give the plan's directory."""
    event = run(ae, site, "plan", *inputs, timeout=TIMEOUT)[-1]
    assert event["event"] == "finished" and event["findings"] == [], event
    directory = site / event["path"]
    assert json.loads((directory / "manifest.json").read_bytes())["blocking"] is False
    return directory


class Bytes:
    """The fields of a solved file in turn, as docs/formats.md lays them out."""

    def __init__(self, data):
        self.data = data
        self.at = 0

    def take(self, count):
        taken = self.data[self.at : self.at + count]
        assert len(taken) == count, "the solved file ends early"
        self.at += count
        return taken

    def byte(self):
        return self.take(1)[0]

    def integer(self):
        return struct.unpack(">i", self.take(4))[0]

    def token(self):
        return self.take(self.byte()).decode("ascii")

    def several(self, read):
        return [read() for _ in range(self.integer())]


def lanes(data):
    """The columns of the lanes of a solved file that has no brace and no support, such as a
    street's, each as `(x, y, z)`, or None where the file says nothing of lanes."""
    file, _ = line_up_to_braces(data)
    assert file.integer() == 0 and file.integer() == 0, "no brace and no support"
    if not file.byte():
        return None

    runs = file.several(lambda: [file.integer() for _ in range(4)])
    return [(x, y, z) for z, first, last, y in runs for x in range(first, last + 1)]


def slots(data):
    """The slots of a solved file, each as `(name, across, up, every, places)`."""
    _, found = line_up_to_braces(data)
    return found


def line_up_to_braces(data):
    """Read a solved file up to the braces of its line. Give the reader there and the slots."""
    file = Bytes(data)
    assert file.take(5) in (b"AEUI\5", b"AEUI\6"), data[:5]
    file.integer()
    file.token()
    file.take(32)
    file.several(lambda: (file.token(), file.integer(), file.take(32)))
    if file.byte():
        file.take(8)

    names = file.several(file.token)
    file.several(lambda: (file.token(), file.several(lambda: (file.token(), file.token()))))
    file.several(lambda: (file.byte(), file.token(), file.integer()))
    assert file.byte() == 1, "a structure has a line"

    file.integer()
    file.several(lambda: file.take(12))
    file.take(12)
    file.several(lambda: (file.integer(), file.several(lambda: file.take(20))))

    def slot():
        name = names[file.integer()]
        across, up, every = file.integer(), file.integer(), file.integer()
        file.integer()

        def place():
            file.integer()
            x, z, y = file.integer(), file.integer(), file.integer()
            return (x, y, z), FACINGS[file.byte()]

        return name, across, up, every, file.several(place)

    found = file.several(slot)
    return file, found


def block_name(cell):
    state = cell["to"]
    properties = ",".join(f"{key}={value}" for key, value in sorted(state["properties"].items()))
    role = cell["owner"]["role"].partition(":")[2]
    return f"{role} {state['block']}" + (f"[{properties}]" if properties else "")


def layers(case, cells):
    """The blocks by mark, and then each layer from the lowest as rows of z with x across."""
    x0, z0 = case.origin
    held = {}
    for cell in cells:
        x, y, z = cell["at"]
        assert 0 <= x - x0 < case.size[0] and 0 <= z - z0 < case.size[1], (case.name, cell["at"])
        held[x - x0, y, z - z0] = block_name(cell)
    marks = dict(zip(sorted(set(held.values())), MARKS, strict=False))
    assert len(marks) == len(set(held.values())), (case.name, "more blocks than marks")

    lines = [f"{mark} = {name}" for name, mark in marks.items()]
    for y in sorted({at[1] for at in held}):
        lines.append(f"layer y {y}")
        for z in sorted({at[2] for at in held if at[1] == y}):
            row = "".join(
                marks[held[x, y, z]] if (x, y, z) in held else "." for x in range(case.size[0])
            )
            lines.append(f"{z:3} {row.rstrip('.')}")
    return lines


def slot_lines(case, found):
    x0, z0 = case.origin
    lines = []
    for name, across, up, every, places in found:
        lines.append(f"slot {name}: across {across}, up {up}, every {every}")
        written = [f"{x - x0},{y},{z - z0} {facing[0]}" for (x, y, z), facing in places]
        lines += ["  " + "  ".join(written[at : at + 6]) for at in range(0, len(written), 6)]
    return lines


def golden(case, cells, found, said):
    lines = [case.name, "solve: " + said, *slot_lines(case, found), *layers(case, cells)]
    return "\n".join(lines) + "\n"


def results(ae, site, found, inputs):
    """Solve and plan the cases of a prepared site, and give the golden text of each."""
    said = solve(ae, site, inputs)
    cells = {}
    for cell in planned_cells(plan(ae, site, inputs)):
        assert cell["kind"] == "write", cell
        cells.setdefault(cell["owner"]["element"], []).append(cell)
    roads = {case.name + "_road" for case in found if case.shape.kind == "tunnel"}
    assert cells.keys() == {case.name for case in found} | roads, sorted(cells)
    return {
        case.name: golden(
            case,
            cells[case.name],
            slots(solved_payload(site, case.name, "solved")),
            said[case.name],
        )
        for case in found
    }


def first_difference(before, after):
    old, new = before.splitlines(), after.splitlines()
    for at, (one, other) in enumerate(zip(old, new, strict=False)):
        if one != other:
            return f"line {at + 1}: {one!r} is now {other!r}"
    return f"{len(old)} lines are now {len(new)}"


def assert_goldens(produced):
    stored = {path.name: path.read_text() for path in GOLDENS.glob("[!.]*")}
    wanted = {name + ".txt": text for name, text in produced.items()}
    assert stored.keys() == wanted.keys(), (
        f"Golden files missing {sorted(wanted.keys() - stored)} or left over"
        f" {sorted(stored.keys() - wanted)}. Run ./gradlew writeTypeGoldens."
    )
    changed = [
        f"{name}, {first_difference(stored[name], text)}"
        for name, text in sorted(wanted.items())
        if stored[name] != text
    ]
    assert not changed, "\n".join(
        ["Golden results changed. Run ./gradlew writeTypeGoldens and read the diff.", *changed]
    )


def assert_every_type(found):
    """A type of the library without its cases would leave the gate, and nothing else would say so."""
    built_in = {name for name, _ in shipped_kits.built_in_types()}
    built_in -= type_cases.NO_CASE | set(type_cases.CONDUIT_TYPES)
    wanted = {
        (name, line, kit)
        for name in built_in
        for line in type_cases.LINES
        for kit in shipped_kits.NAMES
    }
    cases = {(case.type, case.line, case.kit) for case in found}
    assert cases == wanted, (
        f"Cases missing {sorted(wanted - cases)} or left over {sorted(cases - wanted)}."
        " See TYPES in tests/type_cases.py."
    )


def assert_designs():
    written = {**type_cases.files(), "walk.txt": type_cases.walk()}
    stored = {path.name: path.read_text() for path in type_cases.DESIGNS.glob("[!.]*")}
    assert stored == written, (
        "tests/gate-cases/types is not what tests/type_cases.py writes."
        " Run ./gradlew writeTypeGoldens."
    )


def plan_files(directory):
    return {
        path.relative_to(directory).as_posix(): path.read_bytes()
        for path in sorted(directory.rglob("*"))
        if path.is_file()
    }


def assert_repeats(ae, target):
    """Solve and plan one case in two sites, and compare the whole plans byte for byte."""
    found = [case for case in type_cases.cases() if case.name == REPEATED]
    plans = []
    for _ in range(2):
        with private_site(target) as site:
            inputs = prepare(site, found)
            solve(ae, site, inputs)
            plans.append(plan_files(plan(ae, site, inputs)))
    first, second = plans
    assert first == second, sorted(
        name for name in first.keys() | second.keys() if first.get(name) != second.get(name)
    )


def change_library(ae, site, path, old, new):
    """Add a build of this component whose library differs in one place, as a new release would,
    since a locked library cannot be edited where it is."""
    lock = json.loads((site / LOCK).read_text())
    installed = lock["components"].pop("urban_infrastructure").removeprefix("sha256:")
    del lock["libraries"]["urban_infrastructure"]
    changed = site.parent / "changed.jar"
    with zipfile.ZipFile(state(site) / "components" / (installed + ".jar")) as jar:
        with zipfile.ZipFile(changed, "w") as copy:
            for entry in jar.infolist():
                data = jar.read(entry)
                if entry.filename == LIBRARY + path:
                    assert data.count(old.encode()) >= 1, (path, old)
                    data = data.replace(old.encode(), new.encode(), 1)
                copy.writestr(entry, data)
    (site / LOCK).write_text(json.dumps(lock))
    run(ae, site, "component", "add", "--file", str(changed))


def stale(ae, site, inputs):
    """The elements a plan refuses for because their solution is stale. A road that a stale tunnel
    carries is then held by nothing, and the plan warns of that too, since the blocks in the air are
    the design's own. Any other finding fails."""
    event = run(ae, site, "plan", *inputs, expect=1, timeout=TIMEOUT)[-1]
    assert event["event"] == "refused" and event["reason"] == "needs_solve", event
    found = [(one["code"], one["cause"], one["name"]) for one in event["findings"]]
    names = [name for code, cause, name in found if (code, cause) == ("AE3005", "stale")]
    assert names and len(names) == len(set(names)), event["findings"]
    fallen = {("AE4091", "built_in_air", f"{name}_road") for name in names}
    assert all(one[2] in names or one in fallen for one in found), event["findings"]
    return set(names)


def assert_edits_make_stale(ae, site, found, inputs, scratch):
    """With every element solved and accepted, one edit at a time of a type or a kit makes stale
    what uses it and nothing else. Each edit starts from a copy of the accepted site."""
    for path, old, new, uses in EDITS:
        copy = scratch / "edited"
        shutil.rmtree(copy, ignore_errors=True)
        shutil.copytree(site, copy)
        change_library(ae, copy, path, old, new)
        expected = {case.name for case in found if uses(case)}
        assert expected, path
        names = stale(ae, copy, inputs)
        assert names == expected, (path, sorted(names ^ expected))


def solve_every_type(runtime, target):
    """Every built-in type on a straight and a curved line with each shipped kit: the designs and
    the golden results are current, and an edit reaches what uses it."""
    ae = runtime / "ae"
    assert_designs()
    found = type_cases.cases()
    assert_every_type(found)
    with private_site(target) as site:
        inputs = prepare(site, found)
        assert_goldens(results(ae, site, found, inputs))
        assert_edits_make_stale(ae, site, found, inputs, site.parent)
    print(f"solved and planned the built-in types: {len(found)} golden results")


def plan_every_type_again(runtime, target):
    """A plan repeats."""
    assert_repeats(runtime / "ae", target)


TYPE_CHECKS = (solve_every_type, plan_every_type_again)


def write(runtime, target):
    """Write the designs of the gate case and every golden result."""
    validate_runtime(runtime)
    type_cases.write()
    found = type_cases.cases()
    with private_site(target) as site:
        produced = results(runtime / "ae", site, found, prepare(site, found))
    GOLDENS.mkdir(exist_ok=True)
    for path in GOLDENS.glob("*.txt"):
        path.unlink()
    for name, text in produced.items():
        (GOLDENS / (name + ".txt")).write_text(text)
    print(f"wrote {len(produced)} golden results to {GOLDENS}")
    # Imported here since those modules take their golden text from this one.
    import fixture_guides
    import fixture_long_spans

    fixture_long_spans.write_goldens(runtime, target)
    fixture_guides.write_goldens(runtime, target)


if __name__ == "__main__":
    command, *args = sys.argv[1:]
    if command != "write":
        raise SystemExit("expected write")
    write(*map(Path, args))
