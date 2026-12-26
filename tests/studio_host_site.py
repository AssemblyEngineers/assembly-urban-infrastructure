"""Writes the sites that the Studio host checks open, each a copy of the built fixture. The first is
over the gorge of the bridge checks, with a registry that lists the kits' blocks and a road that
crosses the gorge. Beside it are the two that Copy style surveys: `-bents`, where bents are built
by hand, and `-modded`, with a parapet of a block that no pack describes."""

import shutil
import sys
from pathlib import Path

import fixture_survey
from fixture_bridge import ROAD, selectors


def write(fixture, site):
    copy(fixture, site)
    keep(site, selectors(site))
    (site / "road.ae").write_text(ROAD)
    built = beside(site, "bents")
    copy(fixture, built)
    keep(built, fixture_survey.proof_world(built, "built_bridge"))
    drawn(built)
    modded = beside(site, "modded")
    copy(fixture, modded)
    inputs, _, _ = fixture_survey.modded_parapet(modded)
    keep(modded, inputs)
    drawn(modded)


def beside(site, name):
    return site.with_name(f"{site.name}-{name}")


def copy(fixture, site):
    shutil.rmtree(site, ignore_errors=True)
    shutil.copytree(fixture, site)


def keep(site, inputs):
    """Studio picks its own world and registry, so these are the only ones it may find."""
    _, registry, _, snapshot = inputs
    for folder, kept in ((".ae/registry", registry), (".ae/snapshots", snapshot)):
        for saved in (site / folder).iterdir():
            if not saved.name.startswith(kept):
                saved.unlink()


def drawn(site):
    """A design file for the drawing tools, which have none in a site with `site.ae` alone."""
    (site / "copied.ae").write_text("")


if __name__ == "__main__":
    write(Path(sys.argv[1]), Path(sys.argv[2]))
