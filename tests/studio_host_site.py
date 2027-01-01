"""Writes the worlds that the Studio host checks open, each a copy of the built fixture. The first is
over the gorge of the bridge checks, with a registry that lists the kits' blocks and a road that
crosses the gorge. Beside it are the two that Copy style surveys: `-bents`, where bents are built
by hand, and `-modded`, with a parapet of a block that no pack describes. Three more are for whole
sites: `-city`, the ground of the proof case `everything-together` with its road alone, `-built`, the
same with every design of the case, and `-strait`, wide water between two banks."""

import shutil
import sys
from pathlib import Path

import fixture_everything
import fixture_survey
import fixture_viaduct
from fixture_bridge import ROAD, selectors
from fixture_world import ASSEMBLY_FILE, WORLD_FILE, add_design, assembly, state


def write(fixture, site):
    copy(fixture, site)
    keep(site, selectors(site))
    (assembly(site) / "road.ae").write_text(ROAD)
    built = beside(site, "bents")
    copy(fixture, built)
    keep(built, fixture_survey.proof_world(built, "built_bridge"))
    drawn(built)
    modded = beside(site, "modded")
    copy(fixture, modded)
    inputs, _, _ = fixture_survey.modded_parapet(modded)
    keep(modded, inputs)
    drawn(modded)
    city(fixture, beside(site, "city"))
    built = beside(site, "built")
    city(fixture, built)
    for design in fixture_everything.DESIGNS.glob("*.ae"):
        add_design(built, design)
    strait = beside(site, "strait")
    copy(fixture, strait)
    keep(strait, fixture_survey.proof_world(strait, "strait"))
    drawn(strait)


def city(fixture, site):
    """The ground of `everything-together` with the road that runs through it and nothing built."""
    copy(fixture, site)
    for design in assembly(site).glob("*.ae"):
        if design.is_file():
            design.unlink()
    for name in (WORLD_FILE, ASSEMBLY_FILE, "road.ae"):
        add_design(site, fixture_everything.DESIGNS / name)
    proof = fixture_everything.PROOF
    keep(site, fixture_everything.in_plains(site, fixture_viaduct.selectors(site, proof)))
    drawn(site)


def beside(site, name):
    return site.with_name(f"{site.name}-{name}")


def copy(fixture, site):
    shutil.rmtree(site, ignore_errors=True)
    shutil.copytree(fixture, site)


def keep(site, inputs):
    """Studio picks its own world and registry, so these are the only ones it may find."""
    _, registry, _, snapshot = inputs
    for folder, kept in (("registry", registry), ("snapshots", snapshot)):
        for saved in (state(site) / folder).iterdir():
            if not saved.name.startswith(kept):
                saved.unlink()


def drawn(site):
    """An empty design file for the drawing tools to write into."""
    (assembly(site) / "copied.ae").write_text("")


if __name__ == "__main__":
    write(*map(Path, sys.argv[1:]))
