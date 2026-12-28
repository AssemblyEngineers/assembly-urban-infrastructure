"""Road blocks over a carried deck, in the Engine's plans and the two formations."""

import functools
import json
import struct

from fixture_acceptance import solved_payload
from fixture_capture import family, save_capture
from fixture_kits import with_hand_built
from fixture_publication import private_site
from fixture_tunnels import FILLED, ROADS, Ground, block, differences, rock


def held(site, name):
    """Held cells in the two AEFM claim tables, including clears and kept air."""
    data = solved_payload(site, name, "formation")
    assert data[:5] in (b"AEFM\3", b"AEFM\4"), data[:5]
    offset = 5

    def word():
        nonlocal offset
        value, = struct.unpack_from(">i", data, offset)
        offset += 4
        return value

    def token():
        nonlocal offset
        offset += 1 + data[offset]

    rows = word()
    offset += 20 * rows
    openings = word()
    offset += 16 * openings
    for _ in range(word()):
        token()
        for _ in range(word()):
            token()
            token()
    cells = set()
    for _ in range(word()):
        x, z, low, high, _ = (word() for _ in range(5))
        if data[offset] not in (1, 3):
            cells.update((x, y, z) for y in range(low, high + 1))
        offset += 1
    assert offset == len(data)
    return cells


def road(runtime, site, street, marked=True, points=None, radius=None):
    ground = Ground(runtime, site, rock, uses=ROADS)
    end = -55 if street == "slabs" else -56
    if points is None:
        points = [[5, -56, 24], [59, end, 24]]
    bend = f"  radius = [{radius}]\n" if radius else ""
    ground.write(f"""road road {{
  line = {points}
{bend}  width = 5
  kit = "kits/road.aekit"
  street = {street}
}}
""", "road.ae")
    if street == "slabs":
        directory = site / ".ae/registry"
        registry = json.loads((directory / (ground.inputs[1] + ".json")).read_bytes())
        slab = family(False)
        slab["states"] = {
            "default": {"type": "bottom", "waterlogged": "false"},
            "properties": {"type": ["bottom", "top", "double"], "waterlogged": ["false", "true"]},
        }
        registry["blocks"]["minecraft:smooth_stone_slab"] = slab
        ground.inputs = ("--registry", save_capture(directory, registry), *ground.inputs[2:])
    if marked:
        # The road clears the upper half, giving this cut a version 4 formation.
        x, y, z = points[0]
        ground.place({(x, y, z): block("tall_grass", half="lower"),
                      (x, y + 1, z): block("tall_grass", half="upper")})
    return ground


def tunnel(first=12, last=38, kind="std_bored"):
    return f"""tunnel tube {{
  carries = road
  from = {first}
  to = {last}
  type = {kind}
}}
"""


def settle(ground):
    ground.accept()
    shared = held(ground.site, "road") & held(ground.site, "tube")
    assert not shared, sorted(shared)[:8]
    cells = ground.build(notices=FILLED, receipts=True)
    owners = ground.owners
    ground.accept()
    assert not ground.plan(notices=FILLED)
    return cells, owners


def through_a_cut(street, first, runtime, target):
    with private_site(target) as site:
        ground = road(runtime, site, street, marked=street == "slabs")
        if first:
            ground.accept()
            ground.build(notices=FILLED, receipts=True)
        ground.write(tunnel())
        cells, owners = settle(ground)
        if street != "slabs":
            assert solved_payload(site, "road", "formation")[:5] == b"AEFM\3"
        now = ground.now()
        if street == "raised":
            raised = {(x, -55, z) for x in range(17, 44) for z in (22, 26)}
            expected = block("smooth_stone")
        elif street == "slabs":
            raised = {(31, -55, z) for z in range(22, 27)}
            expected = block("smooth_stone_slab", type="bottom", waterlogged="false")
            assert {at for at, state in now.items() if state == expected} == raised
        else:
            raised = set()
        for at in raised:
            assert now[at] == expected, (at, now[at])
            assert (at not in cells if first else owners[at] == "road"), at
        for x in range(17, 44):
            for z in range(22, 27):
                deck = -55 if street == "slabs" and x >= 32 else -56
                for y in range(deck + 1, deck + 8):
                    assert (x, y, z) in raised or (x, y, z) not in now, (x, y, z)
        print("carried", street, "built first" if first else "solved together")


def raised_at_a_mouth(points, radius, first, last, walks, runtime, target):
    """The nearest station of a walk in the opening can lie beyond the tunnel's stretch."""
    with private_site(target) as site:
        ground = road(runtime, site, "raised", points=points, radius=radius)
        ground.write(tunnel(first, last))
        _, owners = settle(ground)
        now = ground.now()
        for at in walks:
            assert owners[at] == "road" and now[at] == block("smooth_stone"), at
    print("kept the raised walks at the mouth", points)


def downhill(runtime, target):
    with private_site(target) as site:
        ground = road(runtime, site, "slabs", points=[[5, -55, 24], [59, -56, 24]])
        ground.write(tunnel(11, 41))
        _, owners = settle(ground)
        expected = block("smooth_stone_slab", type="bottom", waterlogged="false")
        slabs = {at for at, state in ground.now().items() if state == expected}
        assert slabs == {(33, -55, z) for z in range(22, 27)}, sorted(slabs)
        assert all(owners[at] == "road" for at in slabs)
    print("laid just five slabs on the descent")


def moved_and_removed(runtime, target):
    with private_site(target) as site:
        ground = road(runtime, site, "raised")
        ground.accept()
        ground.build(notices=FILLED, receipts=True)
        before = ground.now()
        ground.write(tunnel(8, 19))
        old, _ = settle(ground)
        ground.write(tunnel(32, 43))
        moved, _ = settle(ground)
        now = ground.now()
        for at in old:
            assert now.get(at) == before.get(at), at
        # Removing a design alone leaves its blocks. Return the two plans' predecessors
        # in reverse order, as in the offline rollback check for a wall.
        for cells in (moved, old):
            ground.inputs = with_hand_built(
                site, ground.inputs, {at: previous for at, (previous, _) in cells.items()})
        (site / "tunnel.ae").unlink()
        for file in (site / "data/solved").glob("tube.*"):
            file.unlink()
        assert ground.now() == before, differences(ground.now(), before)[:8]
        ground.accept()
        assert not ground.plan(notices=FILLED)
    print("moved and took out the tunnel over raised walks")


def claims_and_headroom(runtime, target):
    with private_site(target) as site:
        ground = road(runtime, site, "raised")
        ground.place({(25, -53, 24): block("oak_planks")})
        ground.stops(tunnel(), "oak_planks", "somebody built")
    with private_site(target) as site:
        ground = road(runtime, site, "raised")
        short = """tunnel_type short {
  method = bored
  clear_height = 2
  lining = [{ part = lining }, { part = lining where = roof }]
}
"""
        ground.stops(short + tunnel(kind="short"), "two clear blocks", "clear_height")
    print("refused a player's block and a low roof")


DECK_CHECKS = (
    *(functools.partial(through_a_cut, street, first)
      for street in ("raised", "slabs", "yes") for first in (False, True)),
    moved_and_removed,
    claims_and_headroom,
    functools.partial(raised_at_a_mouth, [[3, -56, 10], [59, -56, 36]], None, 10, 36,
                      ((8, -55, 15), (9, -55, 15), (27, -55, 23), (27, -55, 24))),
    functools.partial(raised_at_a_mouth, [[4, -56, 39], [35, -56, 39], [35, -56, 4]], 13, 6, 36,
                      ((36, -55, 33),)),
    downhill,
)
