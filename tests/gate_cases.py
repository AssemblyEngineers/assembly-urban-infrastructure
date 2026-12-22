"""The cases the gate can run. A case is a declaration; `gate_run` does the same steps for each."""

from dataclasses import dataclass
import json
from pathlib import Path
from typing import Callable

from fixture_runtime import ROOT
from gate_capture import DIRT, SOURCE, flat_capture

DESIGNS = ROOT / "tests/gate-cases"


@dataclass(frozen=True)
class Camera:
    """A place worth standing, and where to look from it, in the game's yaw and pitch."""

    name: str
    position: tuple
    yaw: float
    pitch: float

    def teleport(self):
        return " ".join(map(str, ("tp @s", *self.position, self.yaw, self.pitch)))


@dataclass(frozen=True)
class Case:
    """One gate.

    `world` gives the capture the sandbox starts from. `box` is the inclusive box of cells whose
    water and lava are compared, and must lie at least one chunk inside the capture, so that no
    compared cell borders terrain the server generated. An element that needs a solve must be in a
    design file of its own name.

    A water or lava cell that changed without the plan always fails a case.
    `water_diff_must_be_empty` also fails it when the plan itself writes into or out of water or
    lava.
    """

    name: str
    designs: tuple
    world: Callable[[], dict]
    box: tuple
    water_diff_must_be_empty: bool
    wait_ticks: int
    cameras: tuple


def captured(path):
    """A case's world kept as a snapshot file, such as one `ae fetch snapshot` stored."""
    return lambda: json.loads(Path(path).read_bytes())


def require_margin(world, box):
    """The compared box must have a chunk of the capture on every side of it."""
    chunks = world["box"]
    for axis, first, count in ((0, "cx", "count_x"), (2, "cz", "count_z")):
        low, high = box[0][axis] // 16, box[1][axis] // 16
        if low <= chunks[first] or high >= chunks[first] + chunks[count] - 1:
            raise ValueError(f"The compared box {box} reaches the edge of the capture {chunks}")


def bank_world():
    """Flat ground far from spawn, with a pool of water held by a bank one block high.

    Spawn chunks stay loaded on their own, so only the gate's forceload keeps these ticking.
    """
    bank = (((1029, -60, 1029), (1033, -60, 1033)), DIRT)
    pool = (((1030, -60, 1030), (1032, -60, 1032)), SOURCE)
    return flat_capture(63, 63, 3, 3, (bank, pool))


POST = Case(
    name="post",
    designs=(ROOT / "fixture/site.ae", ROOT / "fixture/post.ae"),
    world=lambda: flat_capture(-1, -1, 3, 3),
    box=((0, -64, 0), (15, 8, 15)),
    water_diff_must_be_empty=True,
    wait_ticks=200,
    cameras=(Camera("both posts", (4, -58, 3), -45.0, 15.0),),
)

# The harness's own control. It must fail with a water diff, which also shows that fluid ticks run
# in the forceloaded chunks with no player online.
BANK_LEAK = Case(
    name="bank-leak",
    designs=(DESIGNS / "bank-leak/site.ae", DESIGNS / "bank-leak/breach.ae"),
    world=bank_world,
    box=((1024, -64, 1024), (1039, 8, 1039)),
    water_diff_must_be_empty=True,
    wait_ticks=400,
    cameras=(Camera("the breach from the south east", (1038, -55, 1037), 130.0, 30.0),),
)

CASES = {case.name: case for case in (POST, BANK_LEAK)}
