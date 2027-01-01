# Ground for the proof cases

Urban Infrastructure is to be proven by 22 cases, and each has ground to stand on here. Five of them
are [solved](#solved-cases) with the kind `bridge`, three with the kind `wall`, and one puts [every
kind on one site](#everything-on-one-site). `planTest` also solves on ground made for other cases:
bridges on that of `piers-in-water` and `climbing-curve`, in [`fixture_bridge.py`](../fixture_bridge.py),
a culvert on that of `culvert`, in [`fixture_culverts.py`](../fixture_culverts.py),
fixtures on that of `lamps`, in [`fixture_fixtures.py`](../fixture_fixtures.py), the structures of
[`fixture/unplanned`](../../fixture/unplanned/) on that of `unplanned-structures`, in
[`fixture_unplanned.py`](../fixture_unplanned.py), walls on the terrain `cut`, in
[`fixture_walls.py`](../fixture_walls.py), and a tunnel through the terrain `ridge`, in
[`fixture_tunnels.py`](../fixture_tunnels.py).

[`terrain.py`](terrain.py) makes the ground in code, so one checkout always gives the same bytes and
CI needs no stored world. [`catalog.py`](catalog.py) maps each case to its terrain and box and gives
the points later tests need, such as the ends of a line, the edges of a road and the level of the
water. `CASES[name].world()` returns the capture in the form a live gate case takes as its world.

A box holds whole chunks from the origin, and the capture has one more chunk on every side, because
a gate compares no box that reaches the edge of its capture. A column is bedrock, stone, two blocks
of dirt and a block of grass, with deeper soil where a case needs it, and footings bear on stone
that has two more blocks of stone under it. All water lies inside the box.

The two lakes of `steps` each have a rim, and the ground between the rims lies under the water of
the lower lake. A passage from one lake to the other therefore stands free of the ground there, and
only the walls of a lock or a weir hold its water.

## Cases

| Case | Terrain | Must show |
| --- | --- | --- |
| `ridge-tunnel` | `ridge` | 7 clear blocks throughout, a two-layer roof, ribs and lamps at spacing, 2 layers of cover, and the ridge restored, with the cave lined through |
| `portal-bents` | `valley` | Bents at 12-block centers, founded legs and the crosshead on the soffit |
| `through-arch` | `strait` | Ribs 3 deep, hangers every 4, posts and beams every 8, and a look accepted in game |
| `road-below` | `wide_road` | The bent that would stand in the road is skipped, the span doubles and clearance holds across the full width, with exactly 4 clear at the road's higher side and 5 at the center line |
| `low-soffit` | `valley` | The check fails a deck with 4 clear blocks over the road at the center line and 3 at its higher side, so only a check of the full width fails it |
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

## Solved cases

Each of these has its design in [`tests/gate-cases`](../gate-cases/), in the folder of its name, for
a [live gate](../../docs/reference.md#live-gates) of the same name. The four over the valley and the wide
road come first. A design there bridges the line of its case with `std_bents` in plain stone and a deck 7 wide, which reaches the higher side of the road. It
names the road of the terrain in `crosses` as an element of the [stand-in
road](../../docs/reference.md#the-stand-in-road), since the built blocks of a road stop a bridge that does
not. `planTest` solves and plans each on its ground, builds it into the simulated world and measures
the built blocks, in [`fixture_viaduct.py`](../fixture_viaduct.py). It measures the road as it is
built, 9 columns wide over the valley and 15 over the wide road. That a rollback gives back every
cell is for the live gate to show.

The last three are of walls. `planTest` measures them in
[`fixture_wall_gate.py`](../fixture_wall_gate.py).

| Case | What the built blocks show |
| --- | --- |
| `portal-bents` | Eight bents at 12-block centers, each with two legs 2 by 2 at the edges of the deck, unbroken down to stone with two more under it, under a crosshead 2 deep across the deck. In the columns of the road nothing of the bridge stands from the road's surface up to the deck. A footing may reach under the road |
| `road-below` | The bent at x 57 is left out and the centers around it are 24 blocks apart. Over every column of the road under the deck there are 5 clear blocks on its lower side and 4 on its higher side |
| `low-soffit` | On the line of the case the solve stops and writes nothing. The same line one block higher has 5 and 4 clear. With `clear_over_road = 3` in the gate case `low-soffit-setting` it has 4 and 3, the figures of the table |
| `deleted-bridge` | With the bridge out of the design, the road it carried has one error, `AE4173` for stations 10 to 97. The plan is blocked and `ae apply` refuses it, both before anything is built, when it has the two roads' cells to write, and after the build, when `AE5009` also names the bridge whose blocks stand |
| `through-arch` | Two ribs, each 3 deep and more where it is steep, over a deck 7 wide. Beams stand under the deck every 8 stations from one end to the other, and hangers every 4 from x 27 to 131, where the ribs are over the deck. The ribs come up through the deck so near its ends that only the ends have posts, so this case shows no spacing of posts. No block is in the water. The line is a station shorter at each end than the points of the case, at which length those spacings come out even. [`fixture_long_gate.py`](../fixture_long_gate.py) measures it |
| `hollow-wall` | A `std_retaining` wall on the line of the case, its top at Y 10. Every column of it is unbroken down to at least three courses of rock, and where the pocket of soil lies under its crust it goes through both. Water that reaches into the hollow behind it stays between the two returns, which without them would run to the front and along the whole hollow |
| `wall-and-earthwork` | The wall and an earthwork that lists it in `fits`, with a fill slope of 4, the slope of the cut face itself, since Earthworks takes no steeper ground than that. It raises the column against the wall from 2 below its top to level with it, and the ground behind only rises from there. The hill stands as it was: the earthwork cuts nothing |
| `quay-and-dam` | A `std_quay` and a `std_dam` on their lines. The dam takes the 130 cells of water where the back of its footing and its lower courses stand, no other water of the capture changes, and no water gets past either |

The stop of `low-soffit` comes from the search for places for the supports, before the independent
check runs. It names station 14, the box of the road's blocks under the deck on its higher side and
the road. It does not say how many blocks are missing.

## Everything on one site

The case `everything-together` has its designs in [`everything`](everything/), one file for each
kind: two roads end to end, a bridge and a tunnel that carry them, a
culvert under the road's bank, a wall, lamps, a sewer that passes under the road, a short canal with
a lock and a weir, and an earthwork that fits them all.
`planTest` solves them with one `ae solve --stale`, plans them, builds the plan into the capture,
solves and plans again, and looks at the built blocks, in
[`fixture_everything.py`](../fixture_everything.py). A comment in a design says where it leaves the
line of the case and why.

To add the next kind:

1. Write its elements in a `.ae` file of their own there, and name each in `fits` of `grade.ae`. A
   `water_body` is declared and never solved, so the check counts it neither in the order of the
   solve nor among the owners of cells. The check's capture says that it lies in plains, so that
   Earthworks can dig one.
2. Make room. Up to x 27 the road is `approach`, whose stations may stand on 8 cells of earthwork,
   and the canal runs south of the road on ground that steps down. The earthwork stops unless its
   areas hold every row of what it fits, so widen the area in `grade.ae` to match. The check takes
   the road's ends from `road.ae`.
3. Add to `fixture_everything.py` what the new kind's built blocks have to show, and change there
   what the site now has differently, such as how many lamps stand or where the bank is.

## Checks

`fixtureTests` reads each terrain back and checks what makes it fit its cases. `proofTest`, which
needs the Engine runtime, installs each terrain in a copy of the fixture site and plans a design
with no element over it, at most four at a time. Cases that share a terrain share its plan. The plan
must have no finding and no cell. `check` runs both.

## Real cuts

Some cases also run on a cut of a world that people play on. The cuts are private, in the
organization's test data repository. This repository holds only the name, the SHA-256 digest and the
size in bytes of each, in `REAL_CUTS` of `catalog.py`.

The cuts hold the finished builds, so a structure cannot be solved on the same line there. They are
for measuring and looking at the build a case came from, and for reading by the check. Solving
happens on the synthetic ground. The registry `proofTest` gives a cut is derived from the blocks the
cut shows. That is enough to plan an empty design and not good enough for a solve.

`proofTest` looks for `<name>.json` in `~/Library/Caches/AssemblyUrbanInfrastructure/real-terrain-v1`.
`-PrealTerrainCache=<folder>` or `AE_REAL_TERRAIN_CACHE` names another folder, which has to exist.
A cut that is not there is skipped, and the run lists what it skipped and why.
`-PrealTerrain=absent` or `AE_REAL_TERRAIN=absent` skips every cut without looking. A file whose
size or digest differs from the record fails the run.
