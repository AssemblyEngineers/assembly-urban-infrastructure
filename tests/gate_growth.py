"""Plants beside a proof case's structures, for a run in which the game ticks blocks at random."""

from gate_capture import block_state, with_blocks
from proof.terrain import city_surface

SAPLING = block_state("minecraft:oak_sapling", stage="0")
TREES = ((30, 14), (68, 50), (44, 54), (110, 12), (112, 52), (194, 14), (194, 52), (108, 26))
ROWS = (15, 18, 24, 41, 46, 51)
# Where the crown of an oak would hang over the canal south of the road. The earthwork keeps the space
# over a channel clear, and fells a tree that has a leaf there.
CANAL = (range(28, 63), range(44, 53))
# What random ticks may turn into one another on this ground: plants, snow and open air, and turf.
PLANTS = frozenset(
    f"minecraft:{name}"
    for name in (
        "air", "grass", "oak_leaves", "oak_log", "oak_sapling", "poppy", "snow", "tall_grass"
    )
)
TURF = frozenset({"minecraft:dirt", "minecraft:grass_block"})


def grows(old, new):
    """Whether the game can make this of a cell by growing, covering or withering what is there.
    Water never comes or goes that way."""
    if any(state.get("properties", {}).get("waterlogged") == "true" for state in (old, new)):
        return False
    return any({old["block"], new["block"]} <= kinds for kinds in (PLANTS, TURF))


def leaf(distance):
    return block_state(
        "minecraft:oak_leaves", distance=str(distance), persistent="false", waterlogged="false"
    )


def oak(x, z, top):
    """An oak of four logs on the ground at `top`, each leaf with its true way to a log."""
    cells = {}
    for y, reach in ((3, 2), (4, 2), (5, 1)):
        for dx in range(-reach, reach + 1):
            for dz in range(-reach, reach + 1):
                away = abs(dx) + abs(dz) + max(0, y - 4)
                if 0 < away < 4:
                    cells[x + dx, top + y, z + dz] = leaf(away)
    for y in range(1, 5):
        cells[x, top + y, z] = block_state("minecraft:oak_log", axis="y")
    return cells


def plant(x, z, top):
    """Saplings, flowers, tall grass and thin snow, by turns."""
    turn = (x // 5 + z) % 4
    if turn == 0:
        return {(x, top + 1, z): block_state("minecraft:grass")}
    if turn == 1 and x % 10:
        return {(x, top + 1, z): SAPLING}
    if turn == 1:
        return {(x, top + 1, z): block_state("minecraft:poppy")}
    if turn == 2:
        return {
            (x, top + 1, z): block_state("minecraft:tall_grass", half="lower"),
            (x, top + 2, z): block_state("minecraft:tall_grass", half="upper"),
        }
    return {
        (x, top, z): block_state("minecraft:grass_block", snowy="true"),
        (x, top + 1, z): block_state("minecraft:snow", layers="1"),
    }


def overgrown_city(world):
    """The ground of `everything-together` with trees and plants on both sides of the road. The
    valley stays bare, where the bridge stands, and no sapling stands beside the canal."""
    placed = {}
    for x, z in TREES:
        placed.update(oak(x, z, city_surface(x, z)))
    taken = {(x, z) for x, _, z in placed}
    for x in range(28, 200, 5):
        for z in ROWS:
            if (x, z) in taken or 66 < x < 106:
                continue
            plants = plant(x, z, city_surface(x, z))
            if x in CANAL[0] and z in CANAL[1] and SAPLING in plants.values():
                continue
            placed.update(plants)
    return with_blocks(world, placed)
