# Ground for the proof cases

Urban Infrastructure is to be proven by 22 cases, and each has ground to stand on here. No structure
kind exists yet, so nothing is solved: there is terrain, a catalog and the tests of both.

[`terrain.py`](terrain.py) makes the ground in code, so one checkout always gives the same bytes and
CI needs no stored world. [`catalog.py`](catalog.py) maps each case to its terrain and box and gives
the points later tests need, such as the ends of a line, the edges of a road and the level of the
water. `CASES[name].world()` returns the capture in the form a live gate case takes as its world.

A box holds whole chunks from the origin, and the capture has one more chunk on every side, because
a gate compares no box that reaches the edge of its capture. A column is bedrock, stone, two blocks
of dirt and a block of grass, and footings bear on the stone. All water lies inside the box.

## Cases

| Case | Terrain | Must show |
| --- | --- | --- |
| `ridge-tunnel` | `ridge` | 7 clear blocks throughout, a two-layer roof, ribs and lamps at spacing, 2 layers of cover, and the ridge restored, with the cave lined through |
| `portal-bents` | `valley` | Bents at 12-block centers, founded legs and the crosshead on the soffit |
| `through-arch` | `strait` | Ribs 4 deep, hangers and beams every 6, and a look accepted in game |
| `road-below` | `valley` | The bent that would stand in the road is skipped, the span doubles and clearance holds across the full width |
| `low-soffit` | `valley` | The check fails a deck with 3 clear blocks over the road |
| `hollow-wall` | `cut` | A wall unbroken to bearing on three solid courses, with returns that close the hollow |
| `wall-and-earthwork` | `cut` | The earthwork slopes away from the wall's face, and a second solve gives the same answer |
| `quay-and-dam` | `shore` | A whole-area water diff shows only the stated changes |
| `piers-in-water` | `strait` | Only the cells the piers displace change, by a whole-area diff |
| `culvert` | `culvert` | A channel crosses the road and nothing dams |
| `sewer-network` | `sewers` | Two conduits connect, a third clears them and shafts reach the surface |
| `thin-roof` | `ridge` | Water above the bore stops the job and names the spot |
| `lock-and-weir` | `steps` | No water spreads past the walls, checked after 10 minutes of game time |
| `lamps` | `street` | The median gets double heads, an outer edge gets single ones and light faces the road |
| `deleted-bridge` | `valley` | With the bridge deleted, the carried deck's plan stops with a plain finding |
| `moved-bridge` | `valley` | The moved bridge does not plan until solved again, then old piers return to intact ground |
| `built-since-solving` | `valley` | A house built where a leg goes stops the plan and survives |
| `copy-style` | `built_bridge` | A new bridge looks like the reference, by judgment and not by matching blocks |
| `modded-block` | `gap` | A kit with a block whose connections nothing describes stops the job, which names it |
| `everything-together` | `city` | `ae solve --stale` solves all in order, the checks pass and a second run is byte for byte the same |
| `unplanned-structures` | `workshop` | A covered bridge with rafters, a flying buttress and a cable-stayed fan, each written as a type, solve and pass the check with no code change |
| `climbing-curve` | `climb` | A 9-wide bridge climbs 1 in 6 around a curve with no gap or two-block step, and every lamp stands on the deck |

## Checks

`fixtureTests` reads each terrain back and checks what makes it fit its cases. `proofTest`, which
needs the Engine runtime, installs each terrain in a copy of the fixture site and plans a design
with no element over it, at most four at a time. Cases that share a terrain share its plan. The plan
must have no finding and no cell. `check` runs both.

## Real cuts

Some cases also run on a cut of a world that people play on. The cuts are private, in the
organization's test data repository. This repository holds only the name, the SHA-256 digest and the
size in bytes of each, in `REAL_CUTS` of `catalog.py`.

`proofTest` looks for `<name>.json` in `~/Library/Caches/AssemblyUrbanInfrastructure/real-terrain-v1`.
`-PrealTerrainCache=<folder>` or `AE_REAL_TERRAIN_CACHE` names another folder. A cut that is not
there is skipped, and the run lists what it skipped and why. `-PrealTerrain=absent` or
`AE_REAL_TERRAIN=absent` skips every cut without looking. A file whose size or digest differs from
the record fails the run.
