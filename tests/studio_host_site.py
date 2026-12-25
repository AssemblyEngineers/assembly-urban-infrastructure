"""Writes the site that the Studio host checks open: a copy of the built fixture over the gorge of
the bridge checks, with a registry that lists the kits' blocks and a road that crosses the gorge."""

import shutil
import sys
from pathlib import Path

from fixture_bridge import ROAD, selectors


def write(fixture, site):
    shutil.rmtree(site, ignore_errors=True)
    shutil.copytree(fixture, site)
    _, registry, _, snapshot = selectors(site)
    # Studio picks its own world and registry, so these are the only ones it may find.
    for folder, kept in ((".ae/registry", registry), (".ae/snapshots", snapshot)):
        for saved in (site / folder).iterdir():
            if not saved.name.startswith(kept):
                saved.unlink()
    (site / "road.ae").write_text(ROAD)


if __name__ == "__main__":
    write(Path(sys.argv[1]), Path(sys.argv[2]))
