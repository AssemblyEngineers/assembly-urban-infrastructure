"""Where a fixture world keeps its files, and how `ae` is told which assembly it means.

A world holds its declaration and lock at the top, each assembly in a folder of its own, and
everything `ae` records under `.ae-world`. Design files and data keep their paths, relative to
their assembly. The fixtures' worlds have one assembly. Their functions call the world root
`site`, as servers files do.
"""

import json
import re

ASSEMBLY = "bay"
LOCK = "world.lock"
# The world's own declaration. A folder of designs that has one of its own keeps it beside them.
WORLD_FILE = "world.ae"
ASSEMBLY_FILE = "assembly.ae"
# The commands that work on one assembly. `ae` does not take the only one for granted.
SELECTING = ("plan", "solve")


def assembly(root):
    """The folder that design files and `data` are relative to."""
    return root / ASSEMBLY


def state(root):
    """Plans, captures, registries, jobs, receipts and ownership."""
    return root / ".ae-world"


def world_file(root):
    """The file that names the world and says which components it uses."""
    return root / WORLD_FILE


def assembly_file(root):
    """The file that gives the assembly its dimension and bounds."""
    return assembly(root) / ASSEMBLY_FILE


def receipts(root):
    return state(root) / "history" / "entries"


def bindings(root):
    """The table that says which element each solved file belongs to."""
    return state(root) / "bindings" / f"{ASSEMBLY}.json"


def listed(design):
    """A design file as the world names it, which is how a survey asks for its target."""
    return f"{ASSEMBLY}/{design}"


def full(name):
    """An element's name in plans, results and findings."""
    return f"{ASSEMBLY}.{name}"


def local(element):
    """The name that an element's own files and its design go by, from the name `ae` gives it."""
    assert element.startswith(f"{ASSEMBLY}."), f"{element} is not an element of {ASSEMBLY}"
    return element[len(ASSEMBLY) + 1 :]


def handshake(root):
    """`ae serve` opens a world only for a client that says it knows worlds."""
    name = json.loads((state(root) / "format.json").read_bytes())["world"]
    return {"ae": {"worldFormat": 2, "world": name, "assembly": ASSEMBLY}}


def command(args):
    if args and args[0] in SELECTING and "--assembly" not in args:
        return (args[0], "--assembly", ASSEMBLY, *args[1:])
    return tuple(args)


def world_text(name, uses):
    return (
        f"world {name} {{\n"
        "  format = 2\n"
        "  language = 1\n"
        f"  uses = {json.dumps(uses)}\n"
        "}\n"
    )


def assembly_text(bounds, dimension="minecraft:overworld"):
    """The assembly's file. `bounds` is the box as `ae` writes it."""
    return (
        f"assembly {ASSEMBLY} {{\n"
        f'  dimension = "{dimension}"\n'
        f"  bounds = {bounds}\n"
        "}\n"
    )


def declare(root, name, uses):
    """Write the world's own file, for these components."""
    world_file(root).write_text(world_text(name, uses))
    mark(root, name)


def mark(root, name):
    """`ae` opens a folder as a world only with exactly these bytes here, under the same name as
    the world's own file."""
    state(root).mkdir(parents=True, exist_ok=True)
    (state(root) / "format.json").write_text(
        json.dumps({"features": [], "format": 2, "world": name}, separators=(",", ":"))
    )


def create(root, name, uses, bounds):
    """Start a world with one assembly, in the overworld. Design files that are already in the
    assembly stay."""
    declare(root, name, uses)
    assembly(root).mkdir(exist_ok=True)
    assembly_file(root).write_text(assembly_text(bounds))


def place(root, name, text):
    """Put one file of a folder of designs in its place in a world: the world's own file at the
    top, and every other one in the assembly."""
    if name != WORLD_FILE:
        assembly(root).mkdir(exist_ok=True)
        (assembly(root) / name).write_text(text)
        return
    (world,) = re.findall(r"^world ([a-z_][a-z0-9_]*) \{", text, re.MULTILINE)
    mark(root, world)
    world_file(root).write_text(text)


def add_design(root, design):
    """Copy a design file into a world, by the rule of `place`."""
    place(root, design.name, design.read_text())
