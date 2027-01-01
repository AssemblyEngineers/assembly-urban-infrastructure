"""What each shipped kit has to define, checked without the runtime."""

import re
import unittest

from fixture_runtime import ROOT
from proof import terrain
import shipped_kits
from fixture_world import assembly

# The fields of a type that name something in the kit, as `docs/types.md` marks them.
ROLE_FIELDS = ("part", "footing", "cap", "coping", "rib", "portal", "abutment")

# What the kits hold beyond the names the built-in types use.
OWN_NAMES = {
    "roles": {"deck", "parapet", "gate", "floor", "sill", "lamp_post", "lamp_head"},
    # Only the fan of the fixture slopes its hangers.
    "braces": {"hanger_joint"},
    "sections": {
        "deck_5",
        "deck_7",
        "deck_9",
        "wall_face",
        "bore",
        "culvert",
        "conduit",
        "lock",
        "weir",
    },
    "parts": {"lamp_single", "lamp_double", "bollard", "shaft_cover", "rungs"},
}

# The step a support direction takes in a part, which is written for a path that runs east: how far
# forward, up and to the right.
STEPS = {
    "up": (0, 1, 0),
    "down": (0, -1, 0),
    "east": (1, 0, 0),
    "west": (-1, 0, 0),
    "south": (0, 0, 1),
    "north": (0, 0, -1),
}

# The roles that neither bear nor hold back water or earth, so they need not be whole blocks. Any
# other role, a new one included, has to be.
LOOSE_ROLES = {"curb", "parapet", "cable", "lamp_post", "lamp_head", "hatch", "rung"}

FACES = {"up", "down", "north", "south", "west", "east"}

# Roles whose cells meet in a structure and have to be told apart.
TOLD_APART = (
    ("deck", "beam"),
    ("lining", "invert"),
    ("tunnel_rib", "lining"),
    ("tunnel_rib", "portal"),
    *(
        (role, "footing")
        for role in (
            "pier", "leg", "tower", "bearing", "springing", "anchorage", "wall", "plinth"
        )
    ),
)

# The clear space of each section that is a passage: its width, and its lowest and highest rows over
# the path. A bore is as wide as the widest deck and a culvert as the channel of its proof case.
# Each has its floor on the line.
WIDEST_DECK = 9
CHANNEL_WIDTH = terrain.CHANNEL[1] - terrain.CHANNEL[0] + 1
PASSAGES = {
    "bore": (WIDEST_DECK, 1, terrain.BORE_CLEAR),
    "culvert": (CHANNEL_WIDTH, 1, 3),
    "conduit": (terrain.CONDUIT_SIZE, 1, terrain.CONDUIT_SIZE),
}


def built_in_names():
    """The names the built-in types give to things in a kit, read from the types themselves."""
    types = shipped_kits.built_in_types()
    assert len(types) == 19, [name for name, _ in types]

    def named(fields):
        pattern = rf"\b(?:{'|'.join(fields)})\s*=\s*([a-z]\w*)"
        return {name for _, body in types for name in re.findall(pattern, body)}

    return {
        "roles": named(ROLE_FIELDS),
        "braces": named(("brace", "joint")),
        "sections": named(("section",)),
        "parts": set(),
    }


def joint_entries():
    """The kit's brace entries that a type names as a `joint`, each with the entry it closes."""
    files = [*sorted((ROOT / "library").glob("*.ae")), assembly(ROOT / "fixture") / "types.ae"]
    text = shipped_kits.uncommented("".join(file.read_text() for file in files))
    records = re.findall(r"\{ brace = (\w+) joint = (\w+) ", text)
    return {joint: brace for brace, joint in records}


def support_faults(cells, kit, registry):
    """The cells whose block stands on or hangs from a cell that the grid leaves empty."""
    faults = []
    for at, role in cells.items():
        block, properties = shipped_kits.block_of(kit.roles[role])
        entry = registry[block]
        state = entry["states"]["default"] | properties
        for rule in entry["traits"].get("support", []):
            if rule["when"].items() <= state.items():
                step = STEPS[rule["direction"]]
                if tuple(map(sum, zip(at, step))) not in cells:
                    faults.append((at, role, rule["direction"]))
    return faults


class ShippedKitsTest(unittest.TestCase):
    def setUp(self):
        self.kits = {name: shipped_kits.read(name) for name in shipped_kits.NAMES}

    def test_the_library_ships_these_kits_and_no_other(self):
        found = sorted(file.stem for file in shipped_kits.KITS.glob("*.aekit"))
        self.assertEqual(sorted(shipped_kits.NAMES), found)

    def test_each_kit_defines_every_name_the_built_in_types_use(self):
        used = built_in_names()
        for name, kit in self.kits.items():
            for kind, own in OWN_NAMES.items():
                with self.subTest(kit=name, kind=kind):
                    self.assertEqual(set(), (used[kind] | own) - set(getattr(kit, kind)))

    def test_the_kits_define_the_same_names(self):
        one, other = self.kits.values()
        for kind in OWN_NAMES:
            with self.subTest(kind=kind):
                self.assertEqual(set(getattr(one, kind)), set(getattr(other, kind)))

    def test_no_block_is_waterlogged_or_has_a_block_entity(self):
        registry = shipped_kits.registry()
        for name, kit in self.kits.items():
            for string in shipped_kits.block_strings(kit):
                with self.subTest(kit=name, block=string):
                    block, properties = shipped_kits.block_of(string)
                    self.assertNotEqual("true", properties.get("waterlogged"))
                    self.assertFalse(registry[block]["traits"]["block_entity"])

    def test_a_block_that_needs_support_has_it_in_the_same_grid(self):
        registry = shipped_kits.registry()
        for name, kit in self.kits.items():
            grids = dict(kit.parts)
            for section, drawn in kit.sections.items():
                grids[section] = {
                    (0, up, across): role for (across, up), role in drawn.cells.items()
                }
            for grid, cells in grids.items():
                with self.subTest(kit=name, grid=grid):
                    self.assertEqual([], support_faults(cells, kit, registry))

    def test_a_deck_section_has_curbs_and_parapets_at_its_edges_and_is_as_wide_as_its_name(self):
        for name, kit in self.kits.items():
            for width in (5, 7, 9):
                with self.subTest(kit=name, width=width):
                    half = width // 2
                    surface = {(across, 0): "deck" for across in range(1 - half, half)}
                    edges = {
                        (across, up): role
                        for across in (-half, half)
                        for up, role in ((0, "curb"), (1, "parapet"))
                    }
                    self.assertEqual(surface | edges, kit.sections[f"deck_{width}"].cells)

    def test_a_passage_leaves_its_clear_space_over_the_line_and_closes_it_on_every_side(self):
        for name, kit in self.kits.items():
            for section, (width, low, high) in PASSAGES.items():
                with self.subTest(kit=name, section=section):
                    half = width // 2
                    across, up = range(-half, half + 1), range(low, high + 1)
                    clear = {(a, u) for a in across for u in up}
                    around = {(a, u) for a in (-half - 1, half + 1) for u in up}
                    wider = range(-half - 1, half + 2)
                    around |= {(a, u) for a in wider for u in (low - 1, high + 1)}
                    cells = kit.sections[section].cells.keys()
                    self.assertEqual(set(), clear & cells, "a cell in the clear space")
                    self.assertEqual(set(), around - cells, "a gap around the clear space")

    def test_the_line_of_a_wall_face_is_the_front_of_its_top_under_the_coping(self):
        for name, kit in self.kits.items():
            with self.subTest(kit=name):
                cells = kit.sections["wall_face"].cells
                body = {at for at, role in cells.items() if role not in ("coping", "footing")}
                self.assertEqual(0, max(up for _, up in body), "the line is at the top")
                self.assertEqual(0, max(across for across, _ in body), "the line is at the front")
                self.assertIn((-1, 0), body, "the thickness goes to the left")
                self.assertEqual("coping", cells.get((0, 1)))
                foot = min(up for _, up in cells)
                footing = {across for (across, up), role in cells.items() if up == foot}
                self.assertEqual({"footing"}, {cells[across, foot] for across in footing})
                self.assertGreater(max(footing), 0, "the footing reaches past the front")
                self.assertLess(min(footing), min(across for across, _ in body))

    def test_what_bears_or_holds_back_water_or_earth_is_a_whole_block(self):
        registry = shipped_kits.registry()
        for name, kit in self.kits.items():
            for role in kit.roles.keys() - LOOSE_ROLES:
                with self.subTest(kit=name, role=role):
                    block, state = shipped_kits.state_of(kit.roles[role], registry)
                    full = any(
                        set(rule["faces"]) == FACES and rule["when"].items() <= state.items()
                        for rule in registry[block]["traits"].get("sturdy", [])
                    )
                    self.assertTrue(full, f"{kit.roles[role]} leaves part of its cell open")

    def test_the_parts_of_a_brace_point_the_way_its_line_runs(self):
        """A brace is written for a path that runs east, which the Engine turns: a stair climbs
        that way, a standing member is upright and a level one of a hanger lies along the path. A
        level line of another brace can run across the path, so it takes no block that lies.

        A joint is turned as its line is, and stands under the upper of two blocks and east of the
        lower one. It need not be a stair, but a stair there is upside down, with its whole side to
        the west."""
        registry = shipped_kits.registry()
        joints = joint_entries()
        self.assertEqual({"crossbeam_joint", "hanger_joint", "web_joint"}, set(joints))
        for name, kit in self.kits.items():
            for brace, bands in kit.braces.items():
                stair = ("west", "top") if brace in joints else ("east", "bottom")
                for band, string in bands.items():
                    with self.subTest(kit=name, brace=brace, band=band):
                        block, state = shipped_kits.state_of(string, registry)
                        if block.endswith("_stairs"):
                            self.assertEqual(stair, (state["facing"], state["half"]))
                        level = band in ("flat", "gentle")
                        if level and joints.get(brace, brace) == "hanger":
                            self.assertIn(state.get("axis"), (None, "x"))
                        elif level or band == "steep":
                            self.assertIn(state.get("axis"), (None, "y"))

    def test_a_lamp_has_a_head_on_an_arm_to_one_side_or_one_to_each_side(self):
        for name, kit in self.kits.items():
            heads = {
                part: sorted(
                    (forward, right)
                    for (forward, _, right), role in cells.items()
                    if role == "lamp_head"
                )
                for part, cells in kit.parts.items()
            }
            with self.subTest(kit=name):
                self.assertEqual([(0, 1)], heads["lamp_single"])
                (_, left), (_, right) = heads["lamp_double"]
                self.assertEqual([(0, left), (0, right)], heads["lamp_double"])
                self.assertLess(left, 0)
                self.assertEqual(-left, right)
                half = {
                    at: role for at, role in kit.parts["lamp_double"].items() if at[2] >= 0
                }
                self.assertEqual(half, kit.parts["lamp_single"])

    def test_roles_whose_cells_meet_are_different_blocks(self):
        for name, kit in self.kits.items():
            for one, other in TOLD_APART:
                with self.subTest(kit=name, roles=(one, other)):
                    self.assertNotEqual(kit.roles[one], kit.roles[other])

if __name__ == "__main__":
    unittest.main()
