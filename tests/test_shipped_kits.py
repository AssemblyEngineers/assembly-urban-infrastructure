"""What each shipped kit has to define, checked without the runtime."""

import re
import unittest

from fixture_runtime import ROOT
import shipped_kits

# The fields of a type that name something in the kit, as `docs/types.md` marks them.
ROLE_FIELDS = ("part", "footing", "cap", "coping", "rib", "lamp", "portal", "abutment")

# What the kits hold beyond the names the built-in types use.
OWN_NAMES = {
    "roles": {"deck", "parapet", "gate", "lamp_post", "lamp_head"},
    "braces": set(),
    "sections": {"deck_5", "deck_7", "deck_9", "wall_face", "bore", "culvert", "conduit"},
    "parts": {"lamp_single", "lamp_double", "bollard"},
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


def built_in_names():
    """The names the built-in types give to things in a kit, read from the types themselves."""
    text = shipped_kits.uncommented((ROOT / "fixture/types.ae").read_text())
    types = re.findall(r"^\w+_type (std_\w+) \{$(.*?)^\}", text, re.M | re.S)
    assert len(types) >= 13, [name for name, _ in types]

    def named(fields):
        pattern = rf"\b(?:{'|'.join(fields)})\s*=\s*([a-z]\w*)"
        return {name for _, body in types for name in re.findall(pattern, body)}

    return {
        "roles": named(ROLE_FIELDS),
        "braces": named(("brace",)),
        "sections": named(("section",)),
        "parts": set(),
    }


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
                grids[section] = {(0, up, across): role for (across, up), role in drawn.cells.items()}
            for grid, cells in grids.items():
                with self.subTest(kit=name, grid=grid):
                    self.assertEqual([], support_faults(cells, kit, registry))

    def test_a_deck_section_is_as_wide_as_its_name_with_parapets_at_its_edges(self):
        for name, kit in self.kits.items():
            for width in (5, 7, 9):
                with self.subTest(kit=name, width=width):
                    half = width // 2
                    cells = kit.sections[f"deck_{width}"].cells
                    surface = {across for across, up in cells if up == 0}
                    above = {across: role for (across, up), role in cells.items() if up == 1}
                    self.assertEqual(set(range(-half, half + 1)), surface)
                    self.assertEqual({-half: "parapet", half: "parapet"}, above)
                    self.assertEqual(width + 2, len(cells))

    def test_the_bore_section_leaves_nine_by_seven_clear_over_its_floor(self):
        clear = {(across, up) for across in range(-4, 5) for up in range(1, 8)}
        around = {(across, up) for across in (-5, 5) for up in range(1, 8)}
        around |= {(across, up) for across in range(-5, 6) for up in (0, 8)}
        for name, kit in self.kits.items():
            with self.subTest(kit=name):
                cells = kit.sections["bore"].cells.keys()
                self.assertEqual(set(), clear & cells)
                self.assertEqual(set(), around - cells)


if __name__ == "__main__":
    unittest.main()
