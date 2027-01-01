# Urban Infrastructure reference

Urban Infrastructure is for the things a city needs that aren't buildings, in a Minecraft world.
You write in a text file where a structure goes. [Assembly
Engine](https://github.com/AssemblyEngineers/assembly-engine), which this is an extension of, works
out its blocks from the ground that is there, shows you the plan, and changes the world only when
you apply it. [Earthworks](https://github.com/AssemblyEngineers/assembly-earthworks) shapes the
ground around the structures.

There are eight kinds of structure. A [`bridge`](#bridges) stands on piers, bents or a beam, on an
arch, between trusses or hangs from cables. A [`wall`](#walls) holds a cut, closes around the end of
a passage, stands free or, as a quay or a dam, [holds water](#walls-that-hold-water). A
[`tunnel`](#tunnels) is bored through rock or built as a covered box, and lined. A
[`conduit`](#conduits) is a sewer, a service tunnel or a drain. A [`lock`](#locks) steps a canal
down, a [`culvert`](#culverts) lets water through an embankment and a [`weir`](#weirs) lets water
fall to a lower level. [`fixtures`](#fixtures) are things such as lamps, pylons and bollards set out
again and again.

A type says what a structure is made like, such as how far apart its piers stand. A kit says which
blocks its parts are. [The library](#the-library) has 19 types and two kits, so you need neither of
your own to start.

* **Builders** start with [Your first bridge](#your-first-bridge) and read [Limits](#limits) before
  planning something large. Then [write your own type](your-own-type.md) or [copy the
  style](#copy-style) of a bridge built by hand.
* **Extension developers** can [build and check](#build-and-check) the component, [call its
  API](#api-for-other-extensions) and read the two contracts, for [structure
  types](types.md) and for the [saved formats](formats.md), the files a solver saves its
  answer in.
* **Maintainers** can run the [offline checks](#offline-checks) and the [live
  gates](#live-gates).

## Convert a site first

`ae` 0.6.0 works with worlds. In a site made for `ae` 0.5, which has a `site.ae` beside its
designs, it refuses every other command. If you have no such site, go on to [Your first
bridge](#your-first-bridge).

Before you convert, use the `ae` and Studio that you used for the site to finish or recover any
pending operation, and close both. Then back up the folder and run the preview from it. `bay` is
the name of the assembly that the designs move into. You can choose another, and then use it
wherever this reference says `bay`.

```sh
ae world convert --assembly bay --preview
```

The preview writes nothing. It lists what will move and ends with the command that confirms it,
which has this form.

```sh
ae world convert --assembly bay --confirm "sha256:$fingerprint"
```

Conversion changes no block. The designs and `data/` move into `bay/`, `ae.lock` becomes
`world.lock` and the receipts move to `.ae-world/history/entries/`. `ae world undo-conversion
--preview` shows how to go back, which works until the world's files first change.

The world keeps the components that the site locked. To take another version of this one, delete
its line under `components` and its line under `libraries` in `world.lock`, then add the new jar
with `ae component add --file`. Earthworks is replaced the same way, and has a line under
`components` only. Where a line that you delete was the last of its list, delete the comma at the
end of the line above it too.

## Your first bridge

This section takes you from nothing to a stone arch over a small river, then changes
it, takes it out and rolls that back. `ae` is the Engine's command line program. The sync mod is what
lets `ae` read and change a running server. A world is a folder of design files for one Minecraft
world. It is divided into assemblies, each a folder with its own designs and its own box of the
world.

You need:

* a Minecraft 1.20.1 server on your own computer, with Fabric Loader 0.16.10 or newer
* a new flat world on it, which this section digs a practice valley in
* [Assembly Studio](https://github.com/AssemblyEngineers/assembly-studio), 0.6.0, to accept what
  the solver proposes. It has an app for Macs with Apple silicon. On other computers you run it from
  its source

### Install ae and the sync mod

Get `ae` and the sync mod from the Engine's release
[`ae-0.6.0`](https://github.com/AssemblyEngineers/assembly-engine/releases/tag/ae-0.6.0). Its notes
say how to install both. Then check `ae`.

```sh
ae --version
```

It prints `ae 0.6.0`. If your shell can't find `ae`, add the folder that the installer named to your
`PATH`.

Make a folder for this tutorial with a folder `jars` in it. Download `earthworks-0.1.9.jar` from the
[Earthworks releases](https://github.com/AssemblyEngineers/assembly-earthworks/releases) and
`urban-infrastructure-0.2.1.jar` from the [releases of this
repository](https://github.com/AssemblyEngineers/assembly-urban-infrastructure/releases) into
`jars`.

Put the sync mod in the `mods` folder of your server. Before you start the server, make the file
`config/assembly-sync.properties` in the server folder.

```properties
key = change-this-key
backup_schedule = daily
```

Choose a key of your own from letters, digits, `-` and `_`. `backup_schedule` is your own note of
when the world is backed up. The mod does not start without both lines.

Start the server. Players need no mod.

The mod listens on port 28741, unless the file has a line such as `port = 28742`. It only answers
programs on the same machine. For a server in a container, publishing the port is not enough: run
`ae` inside the container, or a forwarder that passes the port on.

### Make a world

The numbers of this section fit a practice valley in a flat world. Make a new world with
`level-type=minecraft:flat` in `server.properties`, stand near X 32, Z 16 as an operator in creative
mode, and give these commands in the chat. They raise two banks with a river between them. To build
in a world of your own instead, read [A place of your own](#a-place-of-your-own) first.

```text
/fill 0 -60 0 63 -56 31 minecraft:stone
/fill 24 -56 1 39 -56 30 minecraft:water
/fill 0 -55 0 15 -41 31 minecraft:stone
/fill 0 -40 0 15 -40 31 minecraft:grass_block
/fill 48 -55 0 63 -41 31 minecraft:stone
/fill 48 -40 0 63 -40 31 minecraft:grass_block
```

Next to `jars`, make a folder for the world, and create the world in it with one assembly, `bay`.

```sh
mkdir river_crossing
cd river_crossing
ae world create river_crossing --assembly bay --dimension minecraft:overworld \
  --min 0,-64,0 --max 63,319,31
```

It writes `world.ae` and `bay/assembly.ae`. Change `world.ae` so that it has the line `uses`,
which names the components whose kinds the designs use.

```text
world river_crossing {
  format = 2
  language = 1
  uses = ["earthworks", "urban_infrastructure"]
}
```

`bay/assembly.ae` holds the box that you gave as `bounds`, which is the box that the assembly may
change. Keep it on whole chunks: make each X and Z of `min` a multiple of 16, and each X and Z of
`max` one less than a multiple of 16. Run every command from the `river_crossing` folder.

Paths in this reference that start with `data/` are in the assembly's folder, here `bay/data/`.
`ae solve` and `ae plan` work on one assembly, named with `--assembly`, even when the world has only
one. Where this reference writes `ae solve --stale` or `ae plan` for short, give them
`--assembly bay` too.

### Add the components

```sh
ae component add \
  --file ~/.local/share/assembly-engine/ae-0.6.0-*/packs/vanilla-1.20.1/vanilla-1.20.1.jar \
  --file ../jars/earthworks-0.1.9.jar \
  --file ../jars/urban-infrastructure-0.2.1.jar
```

It prints an `added:` line for `vanilla_1_20_1`, `earthworks` and `urban_infrastructure`, and writes
`world.lock`. The first of the three files came with `ae`.

If it stops with `AE8006 unknown_requirement`, the message names the component that is missing, as
in `it requires earthworks`. Add its jar to the command. If the `added:` line for
`urban_infrastructure` is missing, its jar is.

### Fetch the world

Make the file `servers.json` in the `river_crossing` folder.

```json
{
  "sandbox": {
    "port": 28741,
    "key": "change-this-key",
    "sandbox": true,
    "sites": ["/full/path/to/river_crossing"]
  }
}
```

Use the port and key of your server. `sites` lists the world folders that the server serves, so
give it what `pwd -P` prints. `"sandbox": true` says that this is a world for trying things, so
`ae apply` does not first ask what you looked at. The file holds your key, so don't share it.

```sh
ae info --servers servers.json --server sandbox
ae fetch registry --servers servers.json --server sandbox
ae fetch snapshot --servers servers.json --server sandbox --dimension minecraft:overworld \
  --cx 0 --cz 0 --count-x 4 --count-z 2
```

`info` prints the game, mod and protocol versions and the dimensions. Each `fetch` prints `stored:`
and the name of a file. The registry is the list of the server's blocks. The snapshot is a copy of
the ground. `--cx` and `--cz` are the chunk of the box's lowest corner, which is its X and Z divided
by 16 and rounded down. `--count-x` and `--count-z` are how many chunks wide the box is.

If it stops with `ConnectException`, the server is not running, the port is wrong, or the mod is the
one of `ae` 0.5.0, which can listen on an address that `ae` doesn't call. If it stops with
`unauthorized`, the two keys differ.

The next commands name the two files by the first characters of their names. Keep them in two shell
variables, with your own characters.

```sh
SNAPSHOT=3eb66e
REGISTRY=be2130
```

### Draw the bridge and solve it

Make the file `bay/bridge.ae`.

```text
bridge river_bridge {
  path = [[6, -40, 16], [57, -40, 16]]
  width = 5
  type = std_arch
}

earthwork banks {
  areas = [
    { box = { min = [0, -56, 8] max = [13, -24, 24] } },
    { box = { min = [50, -56, 8] max = [63, -24, 24] } }
  ]
  cut_slope = 1
  fill_slope = 1
  fits = [river_bridge]
}
```

`path` runs from one bank to the other, a few blocks onto each. Its Y is the Y of the top block of
the banks. F3 shows the block your feet are in, which is one higher. `width` is the width of the deck. `std_arch` is one of the built-in types. The `earthwork`
shapes the ground where the bridge lands, because it `fits` the bridge. Its two boxes are the ends of
the bridge and stop short of the valley. A slope of 1 lets the ground change by one block for each
column, as the game's own hills do. Leave the two slopes out and Earthworks uses 1 in 3, which often
can't join uneven banks to the bridge.

```sh
ae solve --assembly bay --stale --snapshot $SNAPSHOT --registry $REGISTRY
```

```text
solved: bay.river_bridge, proposal in .ae-world/jobs/<job>/result.json
  1 span of 32 stations. ...
solved: bay.banks, proposal in .ae-world/jobs/<job>/result.json
  Independent terrain checks passed for 476 columns; ...
review set: accept or refuse these proposals together, in a client
```

`bay.river_bridge` is the element `river_bridge` of the assembly `bay`. The indented lines sum up
each result and are cut short here. Their numbers depend on the valley.

Give both `--snapshot` and `--registry`. Without them the command solves nothing and says that it
`cannot tell what waits for a solve`.

If a solve stops, `ae` says why. [When a solve stops](#when-a-solve-stops) says what to do.

A proposal changes nothing until someone accepts it. Studio does this; `ae` has no
command for it yet. Open the `river_crossing` folder in Studio. It asks you once to allow the module
of this extension. Run `Solve everything out of date` from the command palette, press Solve, then
press Accept in Review. Studio writes what the solver saved under `bay/data/`.

Without Studio, copy the files of both jobs by hand. Put the names from the two `solved:` lines in
place of `<bridge-job>` and `<banks-job>`. When a later solve names only one of them, copy only that
one's files. An earthwork has no `formation`.

```sh
mkdir -p bay/data/solved bay/data/stores/urban_infrastructure bay/data/stores/earthworks
mkdir -p .ae-world/bindings
cp .ae-world/jobs/<bridge-job>/solution bay/data/solved/river_bridge.solved
cp .ae-world/jobs/<bridge-job>/solution.formation bay/data/solved/river_bridge.formation
cp -R .ae-world/jobs/<bridge-job>/store/river_bridge bay/data/stores/urban_infrastructure/
cp .ae-world/jobs/<banks-job>/solution bay/data/solved/banks.solved
cp -R .ae-world/jobs/<banks-job>/store/banks bay/data/stores/earthworks/
cp .ae-world/jobs/<bridge-job>/bindings.json .ae-world/bindings/bay.json
```

The last line records which element each solved file belongs to. Without it `ae` reports the files
as stale. A job's `bindings.json` covers every file of its review set, so copy it once. After a
later solve, copy the `bindings.json` of that solve.

### Plan it and look

```sh
ae plan --assembly bay --snapshot $SNAPSHOT --registry $REGISTRY
```

It prints `planned: .ae-world/plans/p-<id>`. Nothing in the world has changed yet. To see the plan
in 3D, use Plan in Studio. For the counts of the bridge, read its report.

```sh
cat .ae-world/plans/p-<id>/reports/urban_infrastructure.bridge.json
```

If it stops with `Planning is waiting for a solve`, the proposals were not accepted, or you changed
the design or fetched the world again since. Solve and accept again.

### Apply it

```sh
ae apply p-<id> --servers servers.json --server sandbox --dry-run
ae apply p-<id> --servers servers.json --server sandbox
```

The first command checks that the plan still fits the world and changes nothing. It prints `dry run
passed`. The second builds the bridge and prints `applied:
.ae-world/history/entries/r-000000000001`. The receipt records what was changed. Go and look.

If it stops with `expectation_failed`, someone changed a block since the snapshot. Fetch the
snapshot again, set `SNAPSHOT`, and solve, accept, plan and apply.

### Change it

Fetch the world again, since it has a bridge in it now, and set `SNAPSHOT` to the new name.

```sh
ae fetch snapshot --servers servers.json --server sandbox --dimension minecraft:overworld \
  --cx 0 --cz 0 --count-x 4 --count-z 2
```

In `bay/bridge.ae`, change `type = std_arch` to `type = std_truss`. Then solve, accept in Studio, plan
and apply as before. The arch is replaced by a bridge between trusses. The plan may warn
`AE5008 block_not_listed`: the earthwork left some blocks alone that it may not replace. The plan
is still written.

### Take it out

Fetch the world again and set `SNAPSHOT`. First make a copy of the design and of what was saved,
which you will need to roll back.

```sh
mkdir ../before
cp -R bay .ae-world/bindings/bay.json ../before/
```

In `bay/bridge.ae`, add `remove = yes` to the bridge.

```text
  remove = yes
```

Solve, accept, plan and apply. Review in Studio says how many blocks go back to what was there
before.

After that, fetch, solve, accept and plan once more. The plan says `AE5007 sets_no_cells` for the
bridge: it changes nothing and needs no apply. Only then is it safe to delete the element. [Taking a
structure out](#taking-a-structure-out) says what else to delete. If you delete it with its blocks
still standing, `ae plan` reports `AE5009` and `ae apply` refuses the plan. Don't delete it yet if
you go on to the next step.

### Roll it back

A rollback undoes one apply. Roll back the one that took the bridge out, and the bridge stands
again. Use the number that the apply which took it out printed.

```sh
ae rollback r-000000000003 --servers servers.json --server sandbox
```

It prints `rolled back: .ae-world/history/entries/r-000000000004`.

A rollback gives back blocks, not files. Put your copy back before you do anything else, so that the
design says again what stands in the world.

```sh
cp -R ../before/bay/. bay/
cp ../before/bay.json .ae-world/bindings/
```

Nothing reminds you of this. Without the copy, a solve can say that there is nothing to give back and
that the element can be deleted, while the bridge stands in the world. If you delete it then,
`ae plan` reports `AE5009 blocks_stand` and `ae apply` refuses the plan. The copy puts that right too.

With the copy in place, fetch, solve, accept and plan again: the plan says `AE5007 nothing_written`,
so the files and the world agree. Instead of copies you can keep `bay/` and `.ae-world/bindings/`
under version control.

A rollback only takes back blocks that are still as the apply wrote them. In a sandbox one changed
block stops all of it. From `ae` 0.5.2 on, what the game does to soil by itself doesn't count. Where
the apply wrote grass, mycelium or dirt and the game has since turned it into another of the three,
or snow has changed it, the rollback still writes back what stood there before.

### A place of your own

In a world with hills and trees, look for this:

* Banks at about the same height on both sides, level within a block or so for 8 blocks to each side
  of the bridge.
* At least 6 clear blocks between the deck and any water. A river at sea level with low banks is too
  low for that. Moving the ends of the bridge doesn't help, so raise the whole path or find higher
  banks.
* No trees near the ends. An earthwork clears a tree only where the snapshot has all of it, so cut
  those that stand in the boxes or lean over them.

These numbers change with the place:

* `bounds` in `bay/assembly.ae`, on whole chunks
* `--cx`, `--cz`, `--count-x` and `--count-z` of `ae fetch snapshot`
* the two ends of `path`
* both boxes of the earthwork. If the bridge runs along Z, turn them round too

Each box covers one end of the bridge, about 5 blocks past the deck to each side, and 16 blocks up
and down. Its edges have to lie on gentle ground. An edge on a steep drop stops the solve, and moving
that edge by a few blocks is the first thing to try.

### When a solve stops

`ae` prints an `AE8026` line and then a `stopped:` line with the element, the job and where the
result is. Under it come the solver's summary and each reason, with the corners of the place it is
about, as in `at 24 -56 13 to 39 -56 19`.

| The reason says | What to do |
| --- | --- |
| `The slopes cannot meet here`, or `The terrain exceeds the Fill slope` | Move the edge of the earthwork's box off the steep ground. Check that the Y of the path is the Y of the banks, and that no box reaches into water. |
| too few blocks `clear over water` | The deck is too low. Raise the path. |
| `a support would stand in water` | Move the ends of the path away from the water, or set `in_water = yes` on the bridge. |
| `This tree cannot be cleared`, or too few `clear blocks above` | Cut the trees at the place the reason names. |

`ae solve --stale` is also refused, with AE8026, while two elements claim the same cell. It accepts
all its solutions or none, and together they would leave a design that can't be planned. Run
`ae plan`, whose AE3004 findings name the elements that conflict, and move or take out one of them.
Until then you can still solve an element alone by its name. Do so for each one that is stale when
you want the plan to show the whole conflict.

## Limits

What each kind can't do. Each group links the section that explains it.

Lines, curves and grades, for [every structure along a line](#a-structures-line-and-stretch):

* A path has 2 to 1,024 corners, all inside the assembly's box.
* Corners are sharp unless you give them a `radius`.
* A run climbs at most 1 block in 6, unless you raise `max_grade`.
* Steeper than about 1 in 4, a deck can sit [several blocks off the even grade](#steps-of-a-climbing-line).

[Bridges](#bridges):

* A deck is an odd width from 1 to 33. The plain stone kit draws 5, 7 and 9.
* The ends hold the ground beside them as it is. On uneven banks an earthwork with the default slopes
  can stop, so give it steeper ones.
* No shipped bridge type paints road markings.
* A deck needs 6 clear blocks over water and 4 over a road, unless the assembly
  [sets other heights](#bridges).
* A road or tunnel under the bridge has to be named in `crosses`, and a bridge that
  [stands beside it](#bridges-beside-each-other) in `beside`. Anything else built between the ground
  and the deck stops it, except the blocks of another bridge where this one sets nothing.
* A suspension bridge needs 10 stations and an arch needs 6. Both look [heavy when short](#arch-truss-and-suspension-bridges).
* [Some bends](#arch-truss-and-suspension-bridges) stop a type whose supports or hangers can't go round them.

[Walls](#walls):

* A wall adds no ground behind it. An earthwork does that.
* A wall takes no `section` from a kit.
* Its top can't step more than `max_step` blocks from one station to the next.
* A [wall that holds water](#walls-that-hold-water) only sees walls that are built, so build the one it ties into first.

[Tunnels](#tunnels):

* A bored station needs `min_cover` of ground over it, except on the approach to a mouth.
* A tunnel can't run where water or lava would get into it.
* A tunnel passes under a road named in `crosses`, never through it.
* Deep sand or gravel, steep fill slopes and steep [covered lines](#covered-tunnels) can stop the earthwork.

[Conduits](#conduits):

* A conduit places no water.
* A tunnel and a conduit that meet are not joined.
* A conduit that follows a road or other element is joined to nothing.
* Moving or deleting built conduits that are joined can leave air behind or stop the others.
* A type with guides, points, sections, braces or slots stops a conduit.

[Locks](#locks):

* The gates don't move. Working gates are for another extension to add.
* A lock is straight. A bend stops it.
* The ground has to hold the water on both sides and carry the chamber floor.

[Culverts](#culverts):

* A culvert is a short passage, and it carries no road itself. The earthwork does.
* The bed may not rise along the flow, or drop more than one block at a time.
* A road over it needs 2 blocks of ground between the culvert's roof and the ground under the road.
* In a long embankment that already stands, the middle of the passage may stay dry.
* An earthwork keeps one opening in each column, so culverts can't lie one over another.

[Weirs](#weirs):

* A weir has no gate and no moving part, so it can't stop the water.
* A weir is straight. It can't follow the line of a road or bridge.
* A dam it spills over has to be [level, straight and along x or z](#a-dams-spillway) where they cross.
* A plan that opened a spillway in a standing dam can't be [rolled back](#open-waterways) once water runs in it, and with an older `ae` or sync mod other plans over running water can fail too. Take the weir or lock out of the design instead.

[Fixtures](#fixtures):

* On a diagonal line, [parts face](#where-parts-stand) only one of two ways.
* A part that would stand outside the assembly's box, or on too tight a bend, is left out without a
  stop.

Kits and [Copy style](#copy-style):

* A structure can't place a block that holds data, such as a sign, a barrel or a bed, so no kit has one.
* Copy style reads bridges, walls and tunnels, and only a straight stretch along x or z.
* It takes natural blocks such as stone, logs and leaves for ground, even when somebody built with them.
* It can't recover signs, barrels, beds or track rails, or a tunnel's niches and side rooms.
* It can't copy a deck wider than 33, a support longer than 64 or more than 64 braces.
* It judges nothing about looks.

## The library

The component's jar carries a library with the 19 [built-in types](types.md#the-built-in-types)
and [two kits](#the-shipped-kits). `ae component add` installs it with the component and locks it in
`world.lock` under `urban_infrastructure`. With `"urban_infrastructure"` in `uses`, a design can
name a type, such as `type = std_bents`.

A structure that names no type has the default of its kind.

| Kind of structure | Default type |
| --- | --- |
| Bridge | `std_piers`, which can be built at any length. A line too short for a pier gets the abutments alone |
| Wall | `std_retaining` |
| Culvert | `std_culvert`, whose barrel grows to its channel |
| Tunnel | `std_bored`, which is as wide as what it carries. A [tunnel](#tunnels) with a path of its own needs `clear_width`, on the tunnel or on a [copy](#copy-a-type) of the type |
| Conduit | `std_sewer`, 3 wide and 3 high inside. `std_drain` is 1 wide and 2 high |

A kind declares its default on its `type` member, so the
solver [finds it without the design naming it](types.md#the-structure-and-its-type).

A design can also hold types of its own, as elements: `bridge_type`, `wall_type`, `tunnel_type`,
`lock_type`, `culvert_type` and `weir_type`. A conduit uses a `tunnel_type`.

The elements of a library share one set of names with your own, which is why the types begin
with `std_`. An element of yours with the name of one of them is `AE2005` `duplicate_name`, reported
at both, and you have to rename yours.

### Copy a type

A locked library is not edited. To change a type, copy its element into a design file of the assembly,
give the copy another name and change that. A copy is an ordinary element, and editing it leaves the
structures that name the original current. Every kind that takes a type solves a copy as it solves a
shipped one. From the world's folder, with
`DIGEST` set to what follows `sha256:` in the `libraries` entry of `world.lock`, the types are in
these files.

```sh
ls ".ae-world/libraries/$DIGEST"/*.ae
```

### Versions

The library has the component's version. It is inside the jar, so a release of the component is a
release of its library. `component.json` states no version of its own: the distribution index lists
each version with the digest of its jar, and `world.lock` records that digest under `components` and
the digest of the library's files under `libraries`.

A run never changes a locked library. To take another version, remove the component's entry from
both `components` and `libraries` in `world.lock` and add the component again.

A release that changes a built-in type makes the saved solution of each structure that uses the type
stale, and the structure has to be solved again. The release notes name every type that the release
changes.

An earthwork that leaves out a member it could take from a `settings` block, and that was last
solved with an `ae` before 0.5.2, is stale (`AE3005`) until you run
`ae solve --assembly bay --stale`, accept the result and plan again. The structures of this library
stay current.

## The shipped kits

The two kits are the looks for structures and the reference for writing your own.

| Kit | What a design writes | Blocks |
| --- | --- | --- |
| Plain stone | `"urban_infrastructure:kits/plain_stone.aekit"` | Stone bricks, polished andesite, smooth stone and cobblestone, with dark oak and spruce timber |
| Modern concrete | `"urban_infrastructure:kits/modern_concrete.aekit"` | Light gray, white and gray concrete, with smooth stone, glass panes and near matches where concrete has no stairs or slabs |

Both define the same names, so a design goes from one to the other by changing `kit` alone:

* the roles and braces that the [built-in types](types.md#the-built-in-types) use, the roles
  `deck`, `curb`, `parapet`, `gate`, `lamp_post` and `lamp_head`, and the brace `hanger_joint`
* the sections `deck_5`, `deck_7`, `deck_9`, `wall_face`, `bore`, `culvert`, `conduit`, `lock` and
  `weir`
* the parts `lamp_single`, `lamp_double` and `bollard`. The first is a lamp with its head on an arm
  to one side and the second has an arm to each side, with `lamp_single` as its `else`, so that
  [fixtures that face the road](#parts-that-face-the-road) put the one at an outer edge and the
  other between two roadways

[The shipped kits](kits.md) shows a picture of every section, brace and part of both.

The Engine holds a block only through its faces, and the blocks of a sloped line meet along edges
and at corners. A brace record of a type closes them with `joint`, which names a brace of the kit
for the blocks that go in between, as [joints](types.md#joints) says. The webs of `std_truss`
and the crossbeams of `std_truss`, `std_arch` and `std_suspension` do. A joined web has a block under
each step, and a joined crossbeam across a road on a slant is a staircase in plan. A kit of your own
needs `crossbeam_joint` for these three types, and `web_joint` for `std_truss`. In a type of your
own, leave `joint` out where no line of the record slopes or runs across the grid, as with an upright
hanger.

A [bridge](#bridges) that names no kit is built of plain stone.

Where a bridge's own deck steps, a kit can say what stands at the edge apart from the rest of it: a
role `curb_step` beside `curb`, or a `_step` role beside any role of the deck's section. Both shipped
kits draw the curb as a top slab. Plain stone closes a step with polished andesite and modern
concrete with a double smooth stone slab. This includes a bend where two stations share a column
and the lower deck surface is directly under the higher one. [The edge of a
step](types.md#the-edge-of-a-step) says which blocks take it.

Where a support, its cap or an abutment stands directly under a top slab of the bridge's own
deck, the bridge lays a double slab of the same block. This also holds on a level deck and with a
kit that gives no step role. A bridge that carries a road leaves its deck to the road, and does this
only to the slabs of its own [underside](#the-underside-of-a-deck).

To change a kit, copy it into the assembly and name the copy, with `DIGEST` as
[above](#copy-a-type).

```sh
mkdir -p bay/data/kits
cp ".ae-world/libraries/$DIGEST/data/kits/plain_stone.aekit" bay/data/kits/my_stone.aekit
```

Change the name after `kit` in the copy too, such as `kit my_stone {`, since the messages of a
stopped solve use it. Then write `kit = "kits/my_stone.aekit"` on the structure.

## Build and check

Start with Git, a Java 25 JDK and Python 3.10 or newer as `python3`. The build uses the Gradle
9.8.1 wrapper and these `org.assemblyengine` modules.

| Package repository | Modules |
| --- | --- |
| Assembly Engine | `extension-api:0.5.28`, `authoring-api:0.2.19` |
| Assembly Studio | `studio-api:2.2.1`, `studio-testkit:2.2.1` (tests only) |
| Earthworks | `earthworks-authoring:0.1.9`, `earthworks:0.1.9` (the component jar, for the offline world) |

The Earthworks version is written once, in
[`gradle/engine-runtime.json`](../gradle/engine-runtime.json).

Set `githubPackagesUsername` and `githubPackagesPassword` in your user Gradle properties, or
set `ORG_GRADLE_PROJECT_githubPackagesUsername` and `ORG_GRADLE_PROJECT_githubPackagesPassword`.
Use a GitHub username and a token with read access to the packages.

The checks also run the real Engine, so `build` and `check` need the
[pinned Engine runtime](#provision-the-engine-runtime) and fail without it. `./gradlew assemble`
builds the component without one.

```sh
git clone https://github.com/AssemblyEngineers/assembly-urban-infrastructure.git
cd assembly-urban-infrastructure
./gradlew spotlessCheck javaQuality build
```

The three production projects keep their source and tests in `src/main/java` and
`src/test/java` respectively.

| Project | Responsibility | Compile-time APIs |
| --- | --- | --- |
| `engine/` | The entry the Engine loads | Extension |
| `authoring/` | The entry the authoring worker loads, and the exported `urban_infrastructure.authoring` and `urban_infrastructure.authoring.check` packages | Authoring, Extension and Earthworks authoring |
| `studio/` | The entry Studio loads | Studio |

The host supplies the APIs, and Earthworks supplies its own classes.
`build/libs/urban_infrastructure.jar` contains the engine classes,
[`component.json`](../component.json), the nested `META-INF/assembly/authoring.jar` and
`META-INF/assembly/studio.jar`, and the [library](../library/) under `META-INF/assembly/library/`.
Entries are stored uncompressed with fixed timestamps, so two
builds of one revision give the same bytes.

The tests hold `component.json` to the pinned API levels and the entry classes, check the
contents of the component jar and that packing the same parts twice gives the same bytes, and
run the Studio module in the published testkit's context, with its `StudioModuleChecks` and
`TokenLint`. [Testing the Studio module](#testing-the-studio-module) lists its other tests.

Compiling main source also checks it for null mistakes with
[NullAway](https://github.com/uber/NullAway), and a mistake fails the build. A value in this
repository's packages or in the Engine APIs is non-null unless it is marked with JSpecify's
`@Nullable`. The check takes the Studio API and Earthworks on trust, because neither says yet what
can be null. Tests and fixture components are not checked.

### Build from a local Maven repository

`-PapiRepository=/absolute/path/to/maven` takes every module in the table from that directory
instead of GitHub Packages. It needs the jars and Maven metadata for each one.

To fill it, run `./gradlew publishAllPublicationsToStagingRepository` in checkouts of the
Engine, Studio and Earthworks at the versions above, and copy each repository it stages into
the one directory. Each README says where its staged repository is. Then run the checks
against the result.

```sh
./gradlew -PapiRepository=/absolute/path/to/maven spotlessCheck javaQuality build
```

### Publish a release

GitHub Packages accepts each version once, so set a new `releaseVersion` in `build.gradle` and in the file
name of [Your first bridge](#your-first-bridge), and merge it to `main` first. Then run the [Publish
API workflow](../.github/workflows/publish-api.yml) on `main` from the repository's Actions page. It has
no Engine runtime, so it stops unless Verify has passed on the same commit. It runs the checks that
need only the published APIs, stages both packages, compares the staged jars with the assembled ones
byte for byte and publishes them.

If one package uploads and the other fails, choose Re-run failed jobs on the same run. The rerun
uploads the missing package and still ends in failure, because GitHub Packages refuses the one it
already has. Check that both packages list the version.

Tag the commit, and attach the component jar to the GitHub release as
`urban-infrastructure-<version>.jar`. Builders download it there, because GitHub Packages asks for an
account.

To build against a commit that isn't released, stage its packages under a version of their own:
`./gradlew publishAllPublicationsToStagingRepository -Pversion=0.0.0-<commit>` puts them in
`build/api-repository`. Only the version in `build.gradle` can go to GitHub Packages.

## Provision the Engine runtime

[`gradle/engine-runtime.json`](../gradle/engine-runtime.json) pins the Engine revision, the Studio
revision whose installer builds it, the digest of the vanilla physics pack, the Earthworks
version and the runtime's `path` below your home directory.

To provision it, run the following from the root of this repository. The Studio installer
builds the pinned Engine without opening the desktop app and puts it at the pinned `path`. It
needs a Java 25 JDK, and the revision check stops before building if that installer would build
a different Engine commit.

```sh
engine_revision=$(python3 -c 'import json; print(json.load(open("gradle/engine-runtime.json"))["revision"])')
studio_revision=$(python3 -c 'import json; print(json.load(open("gradle/engine-runtime.json"))["studioInstaller"])')
sources="$PWD/build/integration"
mkdir -p "$sources" &&
git clone --no-checkout https://github.com/AssemblyEngineers/assembly-engine.git "$sources/assembly-engine" &&
git clone --no-checkout https://github.com/AssemblyEngineers/assembly-studio.git "$sources/assembly-studio" &&
git -C "$sources/assembly-engine" checkout --detach "$engine_revision" &&
git -C "$sources/assembly-studio" checkout --detach "$studio_revision" &&
(
  cd "$sources/assembly-studio" &&
  test "$(cat tools/engine-runtime/runtime-revision)" = "$engine_revision" &&
  ./gradlew :app:installEngine -PengineCheckout="$sources/assembly-engine"
)
```

Delete `build/integration` before running this again, since the clones refuse a directory that
already holds one.

To keep the runtime somewhere else, add `-PengineRuntimes=/absolute/path/to/runtimes` to the
`installEngine` line and set `AE_RUNTIME` to the revision's directory inside it.

Before using a runtime, the build checks its `.installed` record against the pin: the revision,
every listed jar's hash, the launcher's hash, the executables and the physics pack.

## API for other extensions

The Engine part holds [the members every kind of structure shares](#the-members-of-a-structure),
and the authoring part [lays a type out](#laying-out-a-structure-type) for a kind. The entry class of
the authoring worker registers the solvers of the kinds of structure, the tools that place them and
the survey that [copies the style](#copy-style) of a built bridge, and [that of
Studio](#in-studio) the items a builder draws and solves with.

A component that declares a kind of structure requires `urban_infrastructure` and calls these.
The [test structure](#the-test-structure) has a solver of its own that calls them, and the
[test wall](#the-test-wall-and-tunnel) is [solved the shared way](#solving-a-kind-of-structure).

| Package | What to call |
| --- | --- |
| `urban_infrastructure` | `StructureMembers` for the members, their reads and the solved file's inputs, `Solved` for what the solver saved, `StructureForms` for the forms of a type's layout and `SteppedHeights` for the [steps of a climbing line](#steps-of-a-climbing-line) |
| `urban_infrastructure.authoring` | `StructureSolver`, `StructureDesign` and `StructureFormation` to [solve a kind](#solving-a-kind-of-structure), `StructureLine`, `KeepOut` and `SolvedWriter`, with the stops below, `StructureType` and `TypeLayout` for [structure types](#laying-out-a-structure-type), `Supports` for [where a support can stand](#where-a-support-can-stand), with `TypeSupports` for the rows of a type, `TypeTunnel` to [check a proposed tunnel](#checking-a-proposed-tunnel), `Host` to [read a host](#members-of-a-host) and `StructureEdit` to [propose a structure](#proposing-a-structure) |
| `urban_infrastructure.authoring.check` | `StructureCheck`, the [check](#check) of a solved structure's finished cells |

`StructureLine.read`, `requireSteps` and `requireDeckSteps` throw Earthworks' `Refusal`,
`earthworks.authoring.Refusal`, and `KeepOut.met` gives one. The solver returns its `stopped()`.
`SolvedWriter.write` throws `SolvedWriter.TooLarge` or `SolvedWriter.Unlayable` instead, which are
not `Refusal`s, so the solver catches both and returns a `Stopped` of its own with their message.
The `write` that takes no carried boxes throws an `IllegalArgumentException` when the inputs hold
`carries`.

For the [lanes of a host](#members-of-a-host), `SolvedWriter.withLanes(line, columns)` gives a line
with them, `SolvedLine.lanes()` and `HostSlots.lanes()` give them back, and a `SolvedLine`
constructor takes them beside a list of slots. `SolvedLine.slots()` and `HostSlots.slots()` give
every slot, those with no place left included, and `SolvedLine.sweep()` of a line that was read has
only those that follow a section.

`requireSteps` looks at the line before anything is laid. It cannot see what the Engine does with a
sweep beside a slant or a sharp corner, so a solver also calls `requireDeckSteps` on the cells that
`Problem.lower` gives for its deck. Before either, a solver that lays a deck of its own calls
`StructureLine.stepped` with the deck's offsets, `Supports.walked` of the line and a function that
gives the cells of the deck's surface as `Problem.lower` lays them along a line with other heights.
It lays the line it gets back, which has its [steps](#steps-of-a-climbing-line) placed. In its summary a solver adds
`StructureLine.positionsTold`, which names the stations that
[ends given as positions](#ends-given-as-positions) resolved to and is empty without one.

A road component places its steps with `SteppedHeights.place`, from its Engine part or its solver.
The rule in the next sections is the one a structure that carries the road reads its line by, so a
road that placed them another way would lie at other heights than its bridge.

### Depending on this component

A component that uses this one names `urban_infrastructure` in its `requires`, and names nothing
that this one requires. The Engine gives it the exports of this component and of Earthworks, and a
world that lists it in `uses` can use it. Each part of it compiles against one published package:

| Part of the component | Compile dependency |
| --- | --- |
| Authoring | `org.assemblyengine:urban-infrastructure-authoring`, whose POM brings `urban-infrastructure`, `earthworks-authoring`, `authoring-api` and `extension-api` |
| Engine | `org.assemblyengine:urban-infrastructure`, the component jar. It brings nothing, and the engine part names `extension-api` at the level of its own `component.json`, as every component does |

A test runs the libraries, so it names each of them itself: `urban-infrastructure-authoring`,
`urban-infrastructure`, `earthworks-authoring`, `authoring-api` and `extension-api`. The POM asks
for the last four for compiling only, since a world supplies them when the component runs.

Both packages are on GitHub Packages, each with its sources and Javadoc. Reading from there needs
`githubPackagesUsername` and `githubPackagesPassword`, set as in [Build and
check](#build-and-check). `./gradlew publishAllPublicationsToStagingRepository` writes both under
`build/api-repository` of a checkout instead.

The build's version stands as `Implementation-Version` in `META-INF/MANIFEST.MF` of each jar, since
`component.json` has no field for it. A world's `world.lock` names the installed component's digest,
which locates the jar. Run this from the world's folder.

```sh
digest=$(python3 -c 'import json; print(json.load(open("world.lock"))["components"]["urban_infrastructure"][7:])')
unzip -p ".ae-world/components/$digest.jar" META-INF/MANIFEST.MF
```

A solver of any kind can call these libraries, so a road solver can use them on its own line:

| Library | What it does |
| --- | --- |
| [`TypeLayout`](#laying-out-a-structure-type) | Lays a structure type out along a line |
| [`Supports`](#where-a-support-can-stand) | Says where the supports can stand, or why none fit |
| [`TypeSupports`](#where-a-support-can-stand) | Asks `Supports` about any bridge type |
| [`TypeTunnel`](#checking-a-proposed-tunnel) | Checks a proposed tunnel before the caller writes it |
| [`Host`](#members-of-a-host) | Reads a road or another host: its line at its heights, its deck, its roadway and the cells it claims |
| [`StructureEdit`](#proposing-a-structure) | Writes a `bridge`, `wall`, `tunnel`, `conduit` or `fixtures` element as an edit for the caller's own review |

### A road that asks for its bridge

[`tests/lane`](../tests/lane/) is a component built against the two packages above, with
`requires: ["urban_infrastructure"]` and nothing else. Its kind `lane` is a road with the
[members of a host](#members-of-a-host) that may turn and climb. Its solver finds the stations with
no ground under the deck and those with ground far over it. It tries a bridge of the lane's type
over the first, proposes it, and proposes a tunnel of the type in `under` through the second. It
knows neither type by name. Below, `LINE`, `OVER`, `UNDER` and `SOLVED` are the names of the lane's
members, `BRIDGE_KIT` is its declaration of `bridge_kit`, the gap runs from station `first` to
`last` and the hill from `hillFirst` to `hillLast`. The kind also declares `StructureMembers.KEEP`,
so that a design can give it `keep` boxes. `KeepOut.read` takes a kind without that member as one
with no boxes of its own.

```java
// The lane's own line and deck, as a structure that carries it reads them: curved, climbing or
// both, each station at its height. The library can't know which member of the caller gave the
// line, so a refusal is given the member here.
Host road;
try {
  road = Host.read(problem, lane);
} catch (Refusal refused) {
  throw refused.at(new StopSubject(lane.name(), LINE));
}

// From the station before the gap to the station after it.
StructureLine whole = road.line();
var line =
    new StructureLine(
        whole.corners(), whole.radii(), whole.line(), whole.stations(), first - 1, last + 1,
        whole.source());

// The type the lane names, refused at `over`.
StructureType type;
try {
  type = StructureType.read(problem, lane.element(OVER), StructureType.Kind.BRIDGE);
} catch (Refusal refused) {
  throw refused.at(new StopSubject(lane.name(), OVER));
}

// Try a new bridge with no keep boxes, crossings or other bridges in reach.
var roles = new TypeRoles(BODY, DECK, EDGE, FIXTURE);
var kit = lane.kitOrDefault(BRIDGE_KIT);
var deck = TypeDeck.carried(road.width(), 1);
var level = Ground.level(problem.bounds().min().y());
var trial =
    new TypeRequest(line, problem::lower, kit, level, roles, deck)
        .keeping(new KeepOut(lane.name(), List.of(), List.of()));
var settled =
    TypeSupports.of(type, trial)
        .settle(problem, problem.world(), road.claimed(), List.of(), false,
                Set.of(), Optional.empty());
if (!(settled.answer() instanceof Supports.Answer.Placed)) {
  return stopped; // Report the refusals or the unaccounted builder and its cell.
}

// The ends as places, so that the bridge stays where it is when the start of the lane moves.
Position from = whole.stations().get(first - 1);
Position to = whole.stations().get(last + 1);
DesignEdit.NewElement bridge =
    StructureEdit.of(
        StructureEdit.Kind.BRIDGE,
        new Name(lane.name().text() + "_bridge"),
        List.of(
            Edit.word(StructureMembers.CARRIES.name(), lane.name()),
            Edit.word(StructureMembers.TYPE.name(), lane.element(OVER)),
            new Edit(
                StructureMembers.FROM_AT.name(),
                "[" + from.x() + ", " + from.y() + ", " + from.z() + "]"),
            new Edit(
                StructureMembers.TO_AT.name(),
                "[" + to.x() + ", " + to.y() + ", " + to.z() + "]")));

// The stretch under the hill takes a tunnel the same way, which its own solve judges.
Position in = whole.stations().get(hillFirst);
Position out = whole.stations().get(hillLast);
DesignEdit.NewElement tunnel =
    StructureEdit.of(
        StructureEdit.Kind.TUNNEL,
        new Name(lane.name().text() + "_tunnel"),
        List.of(
            Edit.word(StructureMembers.CARRIES.name(), lane.name()),
            Edit.word(StructureMembers.TYPE.name(), lane.element(UNDER)),
            new Edit(
                StructureMembers.FROM_AT.name(),
                "[" + in.x() + ", " + in.y() + ", " + in.z() + "]"),
            new Edit(
                StructureMembers.TO_AT.name(),
                "[" + out.x() + ", " + out.y() + ", " + out.z() + "]")));
return new Solution(SOLVED, data, summary, List.of(), List.of(), List.of(bridge, tunnel));
```

The lane's solved file holds the cells of its [deck](#members-of-a-host), which `Host.deck` gives,
and says which of them stand on nothing, and its lowerer returns a `Form.Span` for each of those, as
[a carried kind does](#what-a-carried-kind-declares). Accepting the solution writes the bridge and
the tunnel into the design. `ae solve --stale` then solves them, and the plan has no finding. The
lane also keeps in its store what it found at each station, as
[a road has to](#what-a-carried-kind-declares), so the ground that a structure takes does not make
a station hang, and the lining it puts over the deck does not hide the hill.

The question holds what the bridge's own solve reads of where the deck lies on the ground, and the
clear heights that the assembly sets in `clear_over_road` and `clear_over_water`, so the lane works
out neither.

This example tries a new bridge in open ground. Give the trial the names of bridges that matter
when other structures are present. A block left by an unaccounted builder gives an unknown answer.
The caller can report that cell or try a different stretch. Only a placed answer warrants an
offer. The trial builds nothing. The bridge's own solve still checks its blocks and ownership.

The trial and the proposal have to mean the same kit. A solver can't read the path of a kit member,
so it could not write a kit of its own into the proposal. The lane therefore writes none, and tries
the type in the kit a bridge gets when it names none: no design writes `bridge_kit`, its default is
`StructureMembers.DEFAULT_KIT`, and the lane stops when one is written. A person who wants another
kit names it on the bridge.

### Proposing a structure

`StructureEdit.of` gives a `DesignEdit.NewElement` for a `bridge`, a `wall`, a `tunnel`, a
`conduit` or a `fixtures` element, from a name and the members the caller wants to set, as they are
written in a design file. A structure on a line of its own takes its corners as `path`. A member
that is left out keeps the kind's default, and
nothing is set that the caller did not give. It refuses, with an `IllegalArgumentException` that
names the fault, a member that the kind does not have or that its solver writes, two values for one
member, a kind's required member left out, a `path` of fewer than two corners, and both or neither
of `path` and `carries`. It reads no value and nothing of the assembly.

Two edits of one solution that add an element of the same name fail the solve, since a solution edits
a name once, so a caller that proposes several gives each its own.

The edit is part of the caller's solution, so a person accepts or refuses it with the rest. The
Engine leaves an element of that name and kind as it is, whatever its members are. So a second solve
proposes nothing, and a road can add a bridge but cannot change it later: a person changes it in the
design. A road therefore gives the ends of a bridge as [places](#ends-given-as-positions),
`from_at` and `to_at`, since stations move when the start of the road does. The new element is
pending until `ae solve --stale` solves it. The solver's component has to require
`urban_infrastructure`, and the world's `uses` has to list it.

### Slots

A structure publishes its [type's slots](types.md#slots) as the Engine's slots. A part kind of
any component binds to one with the `on` and `slot` that the Engine gives every part kind, and
needs nothing from this component to do it. [`tests/pennant`](../tests/pennant/) is one:

```
pennant flags {
  on = deck
  slot = parapet_left
}
```

Where a support's leg has turned from its line, the places of a slot need not all be at one distance
from cells that the Engine can lay the slot from. The solved file has every place, and
[`HostSlots`](#the-slot-points-of-another-host) gives them all. A part that binds with `on` and
`slot` gets the places the Engine can lay, each of them one of the file's, and those can be fewer.

The built-in types have these slots. A name here is the Engine's, so a slot on both sides of a
structure is two names.

| Type | Slots | Where the places are |
| --- | --- | --- |
| `std_piers`, `std_bents`, `std_flared`, `std_beam`, `std_arch`, `std_suspension` | `parapet_left`, `parapet_right` | One over the edge of the deck, where the parapet stands |
| `std_truss` | `chord_left`, `chord_right` | One over the top chord |
| `std_retaining`, `std_dam` | `coping` | Two over the crown |
| `std_quay` | `mooring` | Two over the crown, one block across it |
| `std_headwall`, `std_barrier` | None | |
| `std_bored`, `std_covered` | `wall_left`, `wall_right` | On the wall, one block inward |

A place is where a part's offset 0 goes. Where the structure's own block fills it, as a parapet does,
a part of a higher class of role takes that block, so a part that should stand on a parapet puts its
blocks from one up, as the pennant does. A `fixtures` element does this itself.

A slot needs cells of the structure to stand on, so a bridge that carries another element has none
along that element's deck: of the bridges above, only one on a `path` of its own has `parapet`.

### Compatibility

The public API is the three exported packages: `urban_infrastructure`,
`urban_infrastructure.authoring` and `urban_infrastructure.authoring.check`. Below 1.0, a patch
release only adds to it and a minor release may break it. A break is any of the following.

- Removing a public type or member, or changing its signature.
- Narrowing what a public method accepts.
- Changing the bytes a public writer produces for the same input.

A change to solver results or to package-private code does not break the API. The release notes
record it. A component compiled against 0.2.0 should accept a 0.2 patch at or above it and refuse
other minor versions.

### Solving a kind of structure

`StructureSolver` is the one way in that a bridge, a wall, a tunnel, a conduit and the test wall are
solved by. It reads what the
structure built before from the kind's store and reads the design over the ground as it was then.
It lays the type out, lowers it and holds it to `keep` and the protections. Then it settles the
water, clears trees and plants, gives back the ground of cells the structure holds no more, runs the
[check](#check) and writes the solved file with its formation and the store. A solve stops for what
can't be built, does damage or doesn't match the design, and writes nothing then. Its summary is
the kind's own words, then the stations that [ends given as positions](#ends-given-as-positions)
resolved to, then what the kind says of the check.

A kind writes one subclass of `StructureDesign`, which is read afresh on each solve, and registers
the solver:

```java
registry.solver(
    new SolverDeclaration(new Name("wall"), List.of(WALL), new StructureSolver(Wall::read)));
```

| Method of `StructureDesign` | What the kind gives |
| --- | --- |
| `word` | The word for the kind in a reason |
| `inputs` | What the solved file is bound to, which the lowerer computes in the same way |
| `line`, `keepOut`, `declared` | The line, the boxes the structure may not touch and the box it stays inside |
| `lay` | The type laid out over the ground |
| `summary`, `checked` | What the kind says for review, before and after those stations. `checked` says nothing unless the kind lists the rows that ran |
| `require` | Refusals of the kind's own, after the keep boxes |
| `claim` | What the kind asks of an earthwork that fits it, through a `StructureFormation` |
| `drawing` | What Studio draws of the solved structure, as a `SolvedDrawing`. Left out, nothing |

The check of a kind of another component runs the rows that hold for
[every structure](#check). No method of the kind picks them.

Where the element has `carries`, the solve itself reads the host's line and keeps the surface of
its whole deck out of the structure: no cell there is set, cleared or given back, and a layout that
would set one stops at `cells_allowed`. A host that the solve cannot read stops it with the reason.
In the world that a kind reads the ground from, each cell of that deck that the host
[claims to hold](#what-a-carried-kind-declares) is the host's block and no ground, whether the host
is built there yet or not.
A kind gives `TypeDeck.carried` the host's width, and the solved file then holds the boxes in which
the structure holds the host up. A bridge type and a tunnel type also lay their blocks around the
deck with it. A wall type does not read it for its blocks, so a wall kind lowers its own top under
the deck with `TypeRequest.Choices.topHeight`, which counts from the line: -1 for the deck, and -2
where the type has a coping. Where the deck climbs, each column of such a wall then ends that far
under the deck over it. A wall that asks for no top under the line is laid as it asks, and what of
it would be in the deck stops the solve. No row that [every structure](#check) runs asks whether a
wall stands, so a wall kind brings its own: a row in `CheckKind` for a kind of this component, as
the [wall](#walls) does, a refusal in `require` for one of another.

`claim` pins columns with `column`, cuts one off from its neighbor with `face` and keeps a band
under one clear with `opening`. It cannot claim cells: the solve claims every cell that the
structure holds or gives back.

The kind declares `StructureMembers.FORMATION` beside the members that `StructureMembers.members`
gives. Its lowerer reads the solved file with `Solved.read`, giving it
`StructureMembers.formationFile`, and lays it with `StructureForms.forms`. The solve puts ground
back where the structure built before, so those roles include one of class `EARTH`. The Engine lets
a component lower roles of its own only, so a kind of another component declares its own, and a kind
of this component reads with `StructureRoles.ALL`. Two solved files need authoring API 0.2.6, and
the formation needs `earthworks`.

Another component cannot yet name the roadways or waters below the structure, give a clearing
room over it, run rows of its own in the check or stop with several causes at once. Only a bridge
does those.

### Where a support can stand

`Supports.place` takes the walked line, one row for each support of the type and what is around
them, and answers with every support and its place, or with why there is no layout. It needs no
element of this component, so a road solver can ask it whether a stretch should be a viaduct.
`Supports.ground` hands an answer to `TypeLayout`. The rules and an example are on the class.

`TypeSupports.of` reads any bridge type against the deck of a `TypeRequest`, the same request that
the caller lays the type with, and `question` gives the whole `Supports.Question` for the request's
line and stretch: a row for each of the type's `supports`, its `max_span` and abutments, the deck in
each column, the stations and columns at which the deck already lies on natural ground, and the
assembly's `clear_over_road` and `clear_over_water`. The caller gives the solve, the world and what is
below. The bridge is taken not to set `in_water`. The rows are those of the type as no support has
moved, so a solve of a bridge whose guides move with its supports can answer otherwise.
`Supports.place` is also stricter than the bridge about what is built under the deck. The bridge
lets be what natural ground lies over, away from its supports and abutments, and a question does not
carry that.

Call `TypeSupports.of(type, request).settle(problem, before, carriedCells, below, inWater,
bridges, candidate)`. Give the request its own `keep` boxes with `TypeRequest.keeping`, even
for an empty list. The trial reads all protections for a new element, including those that
allow the caller. If another structure of the host meets this one end to end, the caller
supplies those joints in the `List<TypeRequest.Joint> joints` argument of the full
`TypeRequest` constructor, between `keepOut` and `walls`.

Give `bridges` as a set of the bridge names that matter. For a new bridge give `Optional.empty()`
as `candidate`. For a repeated trial give the existing bridge's name. The trial treats that
bridge's blocks as its own. Where the world has an entry for a cell, the trial sees its first
block there. Without an entry the candidate's block cannot bear.

The trial knows blocks of the caller, the candidate, the given bridges and elements in `below`.
If another element built a block in the way, the answer is `Supports.Answer.Unknown` with the
element and cell. That cell is never free. This answer lets the caller try another place.
Include every bridge in `beside` in the given set. A missing name gives a refusal naming the
neighbor.

It uses the bridge's own placement, asking again when a moved support takes a guide with it. Use
the returned question with `Supports.ground` for a placed answer. The answer includes the final
moves, bearings and span. A refusal gives the ordered stops, including a guide that never settles.
The trial checks abutment bearing, the steps of the lowered deck, clearance over crossed roads
and whether an abutment shares a column with a named tunnel, even with rock between them. A full
solve still checks the laid blocks and ownership. Even after a placed answer it can stop if a
block hits a keep box or a protected box, or if the deck would displace water.

For a carried stretch, keep the host's whole line and its source, as `Host.line()` gives it, and
set the first and last stations of the stretch. Give the host's width in `TypeDeck.carried`. The
trial finds the host's own return outside the stretch and its approaches, so leave the host out
of `crosses`. The returned question includes that roadway where it exists.

Pass `problem.world()` as captured. For each named crossing the trial reads the solved file,
showing writes over the captured world and clears as air. Give a roadway's surface in a
`ROADWAY` entry. The trial adds its off-surface blocks, such as an edge wall, without
extending the road's clear height to them. Give a tunnel as `BUILT`. If the trial cannot
read the file or the caller lacks a role for a needed class, it refuses. For a crossing or
neighbor with markings, pass the caller's overlay role as the fifth argument of `TypeRoles`.
The trial reads the markings with that role. As in the bridge's own solve, a marking on the
road's surface is passed over, and one anywhere else is a block that a support keeps clear of.

For a crossing or neighbor that the calling element does not name directly, the caller can
give what it knows from the design. A peer's solved file is out of reach, even after the peer
is solved. Give its surface in `below` as before and add a final argument to `settle`, for example

```java
var supplied = Map.of(lower.name(), new TypeSupports.Supply(taken, shown));
var result = TypeSupports.of(type, request)
    .settle(problem, problem.world(), carriedCells, below, inWater, bridges, candidate, supplied);
```

Here `taken` is the set of cells the lower element takes, even if the design only gives a
generous bound. `shown` gives the states the caller knows there or elsewhere, including air
for a clear. A solid block in `shown` counts as taken. For cells that the element gives back
as ground (class `EARTH`), pass their positions as the third argument of `Supply` and their
states in `shown`. A cell that the element takes cannot be shown as air. A taken cell with
no known state gives no bearing. A roadway's own clearance
covers its surface. Even with `in_water`, a solid block at a water surface bars a leg.
The trial keeps clear of the supplied footprint and reads the rest from the capture. A wall
that stands outside that footprint is still a built obstruction. The caller must read the
design it uses. The trial never reads a supplied element by name, even if the target names it.

Every result lists the elements known only by design in `designOnly()`, in the order of
`below`. The list is empty for an exact trial. A placed answer and a refusal are both
provisional when this list is nonempty. A generous footprint can rule out a place that
would fit, and a missing wall can move the supports or stop the bridge. The bridge's own
solve decides. An element neither named nor supplied gives `Supports.Answer.Unknown`
with its name and an empty `at()`, including for a neighbor. For an unexplained builder
`at()` gives the cell.

For a bridge in `beside`, give a `Supports.Below` of kind `BESIDE` with its name and the cells
it sets apart from ground it gives back. For a named neighbor without a supply the trial reads
the solved file and checks the cells, whether the neighbor is built yet or not. Even an empty
footprint needs a readable file in this case.
A support, cap, footing or abutment must keep clear of these cells, even where the bridges
share a column. A staged proposal with no solved file can only be tried on its own. Solve it
first and try again with its cells to judge the pair.

Give the grade limit as `TypeRequest.Choices.maxGrade`, a `Rational` that defaults to 1 in 6.
Zero requires a level line. Each drawn leg with two neighboring stations in the stretch must
meet that limit over its full run. The trial reads the corners and radii, so moving the steps
of a deck does not change the grade. The separate `maxStep` limits the steps in the deck.

Read the type, kit, host cells and crossings through the calling problem. Use its lowering and
its captured world. The Engine records the ground rules, clear heights, protections and
cells the placement reads. The caller's own members are in its digest. To make a saved answer stale
when a named input changes, declare a `Read.OfDigest` and save and compare `Element.digestOf` for the
type, crossed elements, bridges in `beside` and a host named separately. Save and compare `Element.dataFileDigest`
for the kit. Do this for refusals too. The trial keeps no answer and chooses no name.

Each leg is a clean rectangle of its size where one fits, and follows the line where it would stand
in the road, stick out from under the deck, miss what it holds or take a column of another support
with `at`. For that `Supports.Walked` says which way the line faces at a station as well as where
its cells are, a `Question` gives a `Supports.Deck`, the offsets of the deck and the height of the
road's surface by station, and a `Row` whose legs hold up a guide gives the offset each holds it at
with `holding`.

A support stands on rock with two more under it. `SupportWorld.bearingBlocks` says which blocks
those are: the rock and ore that Earthworks knows, and bedrock. Soil does not bear, and neither
does anything built. A row with `Bearing.GROUND` stands on one block of rock or of soil that does not
fall, and one with `Bearing.NONE` ends `down` blocks under its top. Earthworks takes a block that an
assembly lists only in `extra_natural` as rock, so an assembly that lists a paving block there makes
its paving bear. A solver gives the same method to the [check](#check), with
`SupportWorld.naturalBlocks`, so that the two agree.

### Checking a proposed tunnel

Call `TypeTunnel.check(problem, question)` before proposing a tunnel for a host. Give
`TypeTunnel.Question` the tunnel type and kit, the whole host line with the requested first
and last stations, the world before the tunnel, all the host's held cells, its crossings and
actual odd width, and the caller's `TypeRoles`. The roles label cells for lowering only.
Use `guardingBore()` for `guard = bore` and `withMaxGrade(limit)` for a written grade limit.
The trial assumes no keep boxes, clear width or cover overrides.

In `before`, show the blocks that crossed elements write off their surfaces as far as you know
them, including walls and water beside a deck. The tunnel's own solve reads those blocks as
standing even before they are built. The trial reads no files of the elements overhead, so its
answer is provisional for unbuilt elements whose blocks you leave out.

Only elements with a line can cross a tunnel. For each element in `crosses`, give a
`TypeTunnel.Crossing` with a `Supports.Below` of kind
`ROADWAY` and its surface cells at their actual heights. List the columns where it stands on
its own ground, at Y0. A column counts at every height of a self-crossing. An empty set means
it stands on its own ground nowhere, as for a fully carried deck or an element known to have
no readable formation. Use `Optional.empty()` when the ground is unknown. The trial then refuses
only if that element lies over the tunnel or a way in. Record the type, kit, host and crossing
inputs, including the evidence for those columns, even for a refusal.

The trial asks `TypeTunnel.neighbors(host)` about existing structures. When proposing new ones,
predict once for each question with new matches, including all those matches in one prediction.
The trial makes no edits or predictions. `Refused` gives the first reason and station. `Fits`
gives the effective ends, the cells kept clear and the elements a bore guard must allow.
Keep the requested ends for the approaches. The full solve checks the cover again, and the
plan checks the fitted ground and other elements.

### Laying out a structure type

`TypeLayout` is the one reading of [the contract for structure types](types.md), for bridges,
walls and tunnels alike. A solver reads the type its structure names with `StructureType.read`, then
calls `TypeLayout.lay` with a `TypeRequest`:

| Part of the request | What the solver gives |
| --- | --- |
| `line` | The `StructureLine` of the structure |
| `lower` | `problem::lower`. The Engine does not give a component the corners of an offset line, so the layout asks it where each station's cell is |
| `kit` | The kit with the type's roles, braces and sections |
| `ground` | A `Ground`: bearing, surface, what becomes of a support and how long an abutment is. `Ground.level` is a level bed |
| `roles` | A `TypeRoles`: the caller's role for each class of part |
| `deck` | A `TypeDeck`: a section of the kit, the deck of the carried element or none |
| `choices` | What the structure says in place of its type |
| `kitPath` | The kit's file as `library:path`, for the stops that name it: the kind's default when the structure leaves `kit` out, else empty |
| `keepOut` | The boxes the structure may not touch, added with `keeping(KeepOut.read(problem))`, so that a block that [joins a loose end](types.md#braces) takes none of theirs |

The result has the `SolvedLine`, the `cells` and the `carried` boxes to save with `SolvedWriter`,
the `forms` to lower them with `Problem.lower`, the walked surface of the structure's own deck for
`requireDeckSteps` and the clear space of a tunnel. A type that cannot be built along the line
throws a `Refusal` that names the type and the record. The lowerer then returns
`StructureForms.lower`, which reads the saved file and gives one walked sweep, cells set one by one
where the sweep had to give up part of a stretch, and a `Form.Carrier` for each saved box. A kind
that reads its saved file itself, as one with a formation such as a bridge does, returns
`StructureForms.forms(structure, solved)`, which gives the same.

The classes that the layout gives its parts are these. A deck is `surface` at the line's height,
`edge` above it and `body` below it. Everything else is `body`, the light of a tunnel among them.
Nothing is `fixture`, `overlay` or `earth`.

A structure carries or crosses an element of another component, such as a road, which is its
host. `Host.read` in `urban_infrastructure.authoring` reads one, the solver's own element or one
that its target names, as the structures of this component do. It gives the whole line with each
station at the height of the deck there, the width, and three sets of blocks:

| Method | Blocks | For |
| --- | --- | --- |
| `deck` | One in each column, at the height of the station nearest to it | What a host lays, and what a structure that carries it claims |
| `surface` | The [roadway footprint](#members-of-a-host), with the heights of both legs beside a sharp corner | `Supports.Below` for a bridge that passes over it |
| `claimed` | Those of `deck` that its formation claims as held | The `owned` of `SupportWorld.of` |

It lays the line with the same code that lays
[a structure's own](#a-structures-line-and-stretch). A host has to keep its members as described
under [members of a host](#members-of-a-host) for it to be read. It refuses one that does not with
Earthworks' `Refusal`, whose stop names no member, so a caller that took the host's name from a
member adds it with `Refusal.at`.

### Check

A solver has its answer checked before it saves it. `StructureCheck.run` takes the cells that
`Problem.lower` gives for the solved file's forms and the snapshot, and knows nothing about how the
solver reached them. It shares no layout code with a solver, which a test holds it to. A solver calls
it on every solve, returns `stopped()` of the report when a row fails and writes no file then. Its
summary lists `ran()`, the rows that ran.

The caller builds one `CheckRequest`:

| Part of the request | What the solver gives |
| --- | --- |
| `kind` | The kind of structure, which picks the rows. `STRUCTURE` has only `supports_keep_their_size` of its own |
| `keepOut` | `KeepOut.read(problem)` |
| `cells` | What `Problem.lower` gives, with the part of each cell |
| `removed` | The cells of the solved file that have no part, which clear a block |
| `declared` | The box the solver says it stays inside |
| `world` | A `CheckWorld`: `problem.world()`, which blocks are natural and which bear, and the bottom of the world. `SupportWorld.naturalBlocks` and `SupportWorld.bearingBlocks` give the two tables from Earthworks' `NaturalGround`. The API gives a solver no way to ask for the bottom, so the caller has to know its dimension: -64 in the overworld |
| `roads`, `water` | A `CheckClearance` for each roadway and water below: its blocks and the clear height over them, from the assembly's `clear_over_road` and `clear_over_water` |
| `deckColumns` | The columns the deck has to cover: one for each station of the structure's stretch |
| `carried` | The blocks of the whole deck of the element the structure carries, or none. The structure may take none of them, and its columns, its caps and the search for floating cells go through them |
| `carriedStretch` | Those of `carried` along the structure's stretch, or none, which are all of the carried deck that `deck_is_continuous` reads. A block here that is not in `carried` is a wrong request and throws |
| `carriedGrounded` | Those of `carried` that the element stands on the ground, as its formation says, which `nothing_floats` takes as held. A request without them has none |
| `own` | The cells the structure has recorded as its own |

A solver that lays a type passes `TypeLayout.members()` as a second argument, which says what the
layout built and joined: each run of a built guide with what it has to reach, each line of a brace
with what its ends are on, and each leg of each support. The rows about members judge the finished
cells against it, and have nothing to judge without it.

A row has a name, which a report and a stop use. Some rows hold for every structure and each kind
has its own beside them, so a later kind adds a table of its rows to `CheckKind`. A bridge's check
runs these, in this order. The third column says which checks run the row.

| Row | What holds | Run for |
| --- | --- | --- |
| `supports_reach_bearing` | Every column of a support that stands on the ground and every abutment reaches its bearing with no gap under it (a block that an end leaves to a [bridge beside](#bridges-beside-each-other) counts as under it), every cap is held, and a leg that ends in the air reaches as far down as its support says. [What holds a structure up](#what-holds-a-structure-up) says how | Bridge, wall |
| `fixed_supports_on_bearing` | A support at a fixed place that stands on the ground, such as a springing, a tower or an anchorage, is on its bearing, or has it at the top of every one of its columns, where the ground holds it. None is missing otherwise | Bridge |
| `supports_keep_their_size` | A leg is a rectangle of its type's `wide` by `long`, turned either way, whole in each column from its top down to the ground that the column stands on, but where the carried deck, a part that ranks no lower or, at an end, a bridge beside holds a block. Nothing under that ground is asked, so a column may stand on a ledge over a hollow. A leg that would stand in the road, stick out from under the deck, miss what it holds or take a column of another support with `at` follows the line instead, and is not measured | Bridge, wall and other structures |
| `nothing_floats` | Every cell shares a face with another on a path to a column of a support that stands on the ground or of an abutment, or is in a piece that lies directly on natural ground, rock or soil, and holds a cell of a deck. The path may run through the carried deck, as the Engine counts it, and through the blocks that an end leaves to a bridge beside. A block of the carried deck along the stretch has to be on such a path too, unless its piece goes on past the stretch, has a block of the world beside it that the plan leaves there, or holds a block that its element stands on the ground. A cell that hangs with such a piece passes with it. Ground that takes a column of a support counts as that column. A support with `bearing = none` counts only where its lowest block stands on firm ground. Any other loose part that lies on the ground floats here, though the Engine would let it be. A type with `floating = yes` is not held to this row | Bridge |
| `guides_are_continuous` | Each run of a built guide, such as a rib, a cable or a chord, is in one piece and reaches what holds it up, or the rock in a column of that, and the guide it carries on from. It also reaches a support that a guide next to it along the line touches, where the two guides touch | Bridge |
| `braces_reach_both_ends` | Each line of a brace, such as a hanger, a post or a diagonal, is whole and reaches what each end is on, by a face or, on the same level, by a corner, as a line on a slant does. An end on a guide that is not built reaches some other block, and a line with two such ends, as a beam under a deck has, touches one anywhere along it | Bridge |
| `roadway_is_clear` | No block of a guide or a support beside the deck stands over it within the type's `clear_over_deck`, 4 unless the type says, the deck's outermost blocks apart, since on a bend the column beside the deck and the one at its edge are at places the same block. A guide that [moves across](types.md#points) is beside the deck only at the stations where it stands beside it. A brace whose two ends are on such things on one side, and its joints, may pass over the deck only above that, or above the `clear_over_deck` of its own record where it writes one. An assembly's `clear_over_road` does not change it | Bridge |
| `fixed_supports_are_apart` | The columns of two supports of different parts at fixed places with a station of the line between them share no block. Two of one part merge, and so may two at neighboring stations, as on the inner side of a bend | Bridge |
| `deck_is_continuous` | The deck covers every column of a station that is not in a gap and none of one that is, is in one piece where it has no gap, and has no hole and no step larger than `max_step` between columns that share a side. A hole is an area of at most 64 columns that the deck closes around. A structure with no deck of its own or carried fails | Bridge |
| `clearance_below` | Nothing of the structure stands in the clear height over a roadway or a water, but that the columns of supports and abutments may stand in water. Their caps may not | Every structure |
| `cells_allowed` | No cell is in a keep box, a protection or a roadway below, or is a block of the carried deck or one the snapshot lacks, whether it is set or cleared. A cell that only gives back the structure's own block may be in a box or a roadway, and so may the [snow and plants](#why-a-solve-stops) that go with what the plan takes or replaces. A cell that is set takes only air, water, a natural block or the structure's own. A waterlogged block that somebody built is none of these | Every structure |
| `inside_declared_box` | Every cell that is set or cleared is inside the declared box, but for a cell that only gives back the structure's own block | Every structure |
| `removals_allowed` | Only air, water, natural blocks, the structure's own cells and the snow and plants that go with what the plan takes or replaces are cleared | Every structure |
| `water_unchanged` | No water is cleared but the structure's own, and no cell that is set or cleared gains water. A block that can be waterlogged is waterlogged exactly where it keeps a source or the game would make one there, and a cleared cell where the game would make one holds water. A source that forms so may not have air, flowing water or a block that water washes away beside or under it, unless a face between them holds the water back. No other block puts water where there is none or makes a source of flowing water. Only a column of a support, an abutment or a [wall](#walls), and a part of a [wall that holds water](#walls-that-hold-water) that can be waterlogged, may take the place of water or stand where it would form, so a guide, a brace or a cap there fails even where it is waterlogged. A block of fixtures that can be waterlogged may stand where water would form, and may hold the water of its own cell. The water of a part that stands already, and of a cell that a plan of fixtures leaves water in, is not judged | Every structure |

A [wall](#walls)'s check runs `supports_reach_bearing` and `supports_keep_their_size`, for its
buttresses and piers, the rows of every structure and these.

| Row | What holds |
| --- | --- |
| `wall_unbroken` | Every column under the top of the wall is whole from the top down to its lowest block, with no other block of the wall below a gap, and reaches down to the tops of the stations beside it. A buttress's block counts where one stands in the column |
| `wall_courses` | Every column under the top has at least the `least_courses` of the type |
| `wall_returns` | Where the ground behind an end is below the top, the wall turns back there as far as `returns` says |
| `wall_top_continuous` | The top steps by no more than `max_step` from one station to the next |
| `footing_on_bearing` | The lowest block of every column of the wall, its footing and returns included, stands on the type's `bearing` |
| `no_hanging_cell` | Every column of the wall stands on a block, and every other cell the wall sets is joined to the ground through the cells of the structure |
| `sealed_face` | Every column under the top of a wall that holds water is a block that holds water back from its lowest to the level, with ground under it, and each column shares a face with the next |
| `ends_tied` | Past each end of a wall that holds water, in the four blocks that its line would go on, water from the front cannot get behind the wall at or under the level. A block that an element wrote which follows the wall opens no end |

A report sees only what these rows ask. The deck row does not see a notch in one side of a deck, or
a lane that is missing beside the line. A stretch that passes over itself at another height fails it,
since it reads the highest block of each column.

The check is independent of the solver: it compares the finished cells with what the type and the
structure ask for, not with an idea of a proper bridge. What they ask reaches it in the second
argument, `CheckMembers`, whose `asked` holds the clear height, `floating`, what the abutments stand
on and `max_step`.

A stop names the first failed row, its sentence and its 16 lowest cells by y, then z, then x, and
how many more there are, and then every other failed row. All rows run.

The check reads each block with `blockState`, and it reads every cell the structure sets or clears.
Building a structure therefore makes its solution stale, and it has to be solved again. A kind gives
the cells it recorded as `own` for that solve, and the rows then let it stand on itself. A solve
needs a snapshot of everything the structure touches and of the blocks under what holds it up.

The check's time grows in proportion to the cells. Its budget is one second for a bridge of 1,200
stations, which `CheckedLayoutTest` holds it to. With piers such a bridge has about 46,000 cells and takes
about 60 ms, twice that on its first run. A `std_suspension` of 41 stations, with about 15,000
cells, takes about 90 ms on its first run and 20 to 40 ms after that.
These were timed over a snapshot held in memory, so they leave out what the Engine takes to record
each block that is read.

#### Why a solve stops

A type says what a structure is, and does not hold anybody to one kind of it. Taste is not the
solver's concern. A solve stops for three reasons only:

1. It can't be built: two parts need one block, a name is not in the kit, or a value means nothing.
2. It would do damage: it takes somebody's block, or enters a keep box, a protection or the room
   over what it crosses.
3. The result does not match the design: the type says a hanger reaches the deck, and it ends a
   block short.

A block that is not the element's own, and that would lose what holds it where a solve takes a block
away, such as a torch on a deck or a lamp on its parapet, stops no solve. It stays, the review says
how many blocks lose what holds them there and names the first, and the plan judges them by the
Engine's rules: it cannot be applied where one would be left floating (`AE4090`), and it is refused
where one that falls, such as an anvil, would be left over a cell that is emptied (`AE4162`).
Natural ground, plants and snow that hang on what a solve takes away go with it, for a structure and
for fixtures, as snow on a lamp does when the lamp moves. A structure takes leaves, vines and a log
that grown leaves touch in the same way. Fixtures leave those, but for a vine that leans on a block
that the plan takes or replaces, which goes as below. Where rock, soil, leaves or logs touch a block
that somebody built, face to face, they all stay with what stands on them, as soil does under a torch.

Snow and the plants of natural ground go with the block they lean on, whatever stands beside them:
those on a block that the plan takes or replaces, those that hang under it, vines, glow lichen and
sculk veins on its side once no other face holds them, and what grew on these in turn, such as the
rest of a cactus. So do mangrove propagules, wither roses, frogspawn and the roots, sprouts and fungi
of the Nether. Pointed dripstone, amethyst buds and the torchflower and pitcher crops stay, since
people place them. Cover goes even where the plan puts ground back that would carry it, since the
Engine refuses a plan that writes the block under a plant and leaves the plant (`AE5004`). Where one
of them held water, as kelp does, the water stays.

A protection keeps what is in it. A `keep` box keeps its cover too, but for the cover on a block of
the element's own that the plan takes away, which goes with that block: a box over parts takes them
with the snow on them. What is kept is left for the plan to judge.

Snow that falls or a plant that comes up after a solve may not make the solve stale. Where the plan
then finds `AE5004` for it, solve the element again by name, and its plan takes the cover away.

Clearing a structure's way is stricter: a solve stops where taking a tree, a plant or snow out of it
would leave on nothing anything but plants, leaves and vines, such as planks on snow on a deck.

A rule that is none of these is a default of a type or a setting that a person can change, or it is
not there. Each later kind of structure follows this, and a new stop or row joins the tables here with
its reason.

| Row of the check | Reason | What changes it |
| --- | --- | --- |
| `supports_reach_bearing` | Design: the type stands the support on the ground, or says how far a hanging leg reaches | A support's `bearing` and `down`, a type's `abutment_bearing` |
| `fixed_supports_on_bearing` | Design: the same, for a support at `at` | `bearing` |
| `supports_keep_their_size` | Design: the type says how thick a leg is | A support's `wide` and `long` |
| `wall_unbroken`, `footing_on_bearing`, `no_hanging_cell` | Damage: a wall that hangs or has a gap | The type's `bearing` |
| `wall_courses` | Design: the wall is shallower than the type asks | `least_courses` |
| `wall_returns` | Design: the wall leaves open what it closes | `returns` |
| `wall_top_continuous` | Design: the top is not the one asked for | `max_step`, `top`, `top_height` |
| `nothing_floats` | Damage: a block that nothing holds | `floating` |
| `guides_are_continuous` | Design: a guide that the type draws is broken or ends short | The type |
| `braces_reach_both_ends` | Design: a brace ends short of what it joins | The type |
| `roadway_is_clear` | Design: something stands in the clear height the type asks for | `clear_over_deck` |
| `fixed_supports_are_apart` | Can't be built: two parts need one block | One part for both |
| `deck_is_continuous` | Design: the deck is not the one asked for | `gaps`, `max_step` |
| `clearance_below` | Damage: it enters the room over a road or water | `clear_over_road`, `clear_over_water` |
| `cells_allowed` | Damage: a keep box, a protection, a road or somebody's block | `keep` |
| `inside_declared_box` | Damage: a block outside what the solve said it would touch | |
| `removals_allowed` | Damage: it would remove somebody's block | |
| `water_unchanged` | Damage: it would take or move water | `in_water` |

| Stop of a bridge's solver | Reason | What changes it |
| --- | --- | --- |
| A name, a section, a brace or a role that the kit or the assembly lacks, or a block that the Engine cannot turn | Can't be built | The kit |
| A value outside its range, two members or fields that contradict each other, a gap outside the line or over every station, a setting outside 0 to 64 | Can't be built | The value |
| A line of fewer than 2 stations, a support longer than the structure, a deck too wide for a bend, a line that leaves the assembly or that the format cannot hold | Can't be built | |
| Ground that a support or an abutment has to bear on and the snapshot does not hold | Can't be built | The assembly |
| A brace with nothing to be placed from, or a slot that the Engine cannot place | Can't be built | The type |
| A step of the deck larger than `max_step`, a run steeper than `max_grade` | Design | `max_step`, `max_grade` |
| A span over `max_span`, or no layout that keeps `least` | Design | `max_span`, `least`, `span` |
| A support that the type stands on the ground and that finds none, or that the ground takes whole where the deck does not lie on it | Design | `bearing` |
| An abutment with nothing that bears under it | Design | `abutments`, `abutment_bearing` |
| A part of a cap that nothing would hold | Damage | The type |
| A keep box, a protection, a road, something built or water in the way of the structure or of a support | Damage | `keep`, `crosses`, `beside`, `in_water`, `clear_over_water`, the line |
| A water source that the plan would make and that could pour out | Damage | |
| A block under water that falls or flows, which would turn it onto dry ground | Damage | |
| Leaves or vines whose trunk the snapshot lacks, a tree that cannot be felled cleanly, logs that no grown leaf touches | Damage | |
| A carried deck over blocks of the bridge's own | Damage | Roll the bridge back |
| A block that somebody changed in a cell of the built bridge | Damage | Put the block back, or roll back the plan that built the bridge |
| A solved file without its store, or a store without its solved file | Damage: what the last plan took could not be given back | Put both back as they were |
| A change of the assembly's height since the last solve | Can't be built: the store holds what the bridge took against the assembly's height | Put the height back |

| Stop of a wall's solver, beside those a bridge has too | Reason | What changes it |
| --- | --- | --- |
| Ground under a column, a return or a step of a batter that bears nothing | Design | `bearing`, the line |
| Nothing that bears far enough under the top for `least_courses` | Design | `least_courses`, `top`, the line |
| A top that would step by more than `max_step` | Design | `max_step`, `top`, `top_height`, the line |
| A wall whose own blocks would be all that holds water back from an open cell | Can't be built: an ordinary wall is not built to be tight | The line, `holds`, or leave some of the bank |
| A cell that water passes under the top of a wall that holds water, or under it | Design | The kit, `bearing`, the line |
| An end of a wall that holds water that is open | Design | The line, `water_level`, `holds` |
| A `water_level` above what the wall can hold, or on a wall that holds no water | Can't be built | `water_level`, the wall's height, `holds` |
| `top`, `top_up` or `top_height` beside `carries` | Can't be built: the deck sets the top | Leave them out |
| `top_up` beside `top = line` or `top_height`, the wall's or its type's | Can't be built: the line sets the top | Leave `top_up` out |

#### What holds a structure up

The rows find a support, an abutment and the deck by the parts of the cells alone. The deck is the
cells of the `surface` role and those of `carried`. A column of a support is a `body` part with a
tag from `t501` to `t600`, a cap the same tag followed by `c`, and an abutment one with `t500`. At an
odd station each ends in one more `x`. The tags are those of [which cell
wins](types.md#which-cell-wins).

* A column goes down through the other cells of the structure and the carried deck to the first
  block of the world, which has to bear: a block that bears with two more under it, as [structure
  types](types.md#words) say, or for [`bearing = ground`](types.md#supports) one block of
  firm ground. No column of a support that stands on the ground is let off.
* A column of an abutment that does not reach rock is let off when the block directly under it is
  natural ground and no plant, and it shares a side with a column of the same abutment that does.
* Each connected stretch of a cap has to share a face with a column of its own support, or have the
  deck or other cells of the structure above it, or lie on bearing rock.
* Where a support has a cap and no column at all, a stretch of the cap that does not lie on rock is
  held when the deck or the structure is above it and bearing rock stands close by: within one block
  sideways of its cells, at the height of the block under its lowest cell or one below that. Over
  water it is not held.

Which columns a support ought to have cannot be read from its cells. A leg that is missing
altogether beside one that stands is not seen, and neither is a whole place of a repeated support
when its cap hangs from the deck.

A patch of soil two or more blocks wide with no rock under it can stop the solve of a type that asks
for rock. An abutment column that ends over it is let off only beside one that reaches rock, and on a
slant there may be none. `abutment_bearing = ground` takes the soil.

### Members of a host

| Member | Type | Meaning |
| --- | --- | --- |
| `line` | Positions | The corners in order. The y of a corner is the y of the surface block there |
| `radius` | Integers | One radius for each inner corner, 0 for a sharp one. The member has to be declared. An optional one that is left out means every corner is sharp |
| `width` | Integer | The deck width in blocks, odd |

A structure that carries an element reads all three. It counts the stations and works out their
heights as follows.

* The line is laid in plan with Earthworks' `Line`, which ignores the heights. It passes through
  each sharp corner and rounds the others.
* A station is one cell of the finished line's walk, counted from 0 at the first corner, curves
  included.
* The two ends and each corner where the line does not turn in an arc lie on stations. A corner
  between the ends has the last station of the line made of the corners up to it.
* A line that folds back on itself is refused. It folds at a corner where the walk of that
  shorter line is not the start of the whole line's walk, or where a station does not come after
  the one before it. A walk undoes a step that goes straight back, so laying the next leg can
  take cells out from before a corner. Between two diagonal legs this refuses a sharp turn of 90
  degrees to one side and takes the same turn to the other. A radius of 1 at the corner lays both.
* A corner that the line rounds, and so does not pass through, has the station nearest to it in
  plan, the earlier one when two are as near, from the corner before it to the next one that the
  line passes through.
* Between two corners the height changes evenly from station to station, worked out in whole
  numbers and rounded once to a whole block, with halves going up. A run on a slant has a station
  for each step along x or z.
* Where those heights would step the deck two blocks or more between two columns that share a side,
  the heights are those of [the steps of a climbing line](#steps-of-a-climbing-line). The columns
  are those of `Line.cells(width)`, each with its nearest station.

A structure that crosses a road reads its roadway footprint, which comes from the same three
members. The footprint is the columns of `Line.cells(width)`, each with the height of the
station nearest to it in plan, or of the earlier one when two are as near. Where the line passes over
itself, a column under both decks has both heights. For that, the band of each run between two
corners that lie on stations is also laid by itself, so beside a sharp corner a column can have the
heights of both legs. A host does not lay the footprint: it lays its deck, which has one block in
each of these columns. `Host.surface` gives the footprint and `Host.deck` the deck.

A bridge also keeps `clear_over_road` over a lower return of the road it carries and keeps its
supports out of that roadway. Leave the carried road out of `crosses`. At each end the approach
lasts as long as each station's band touches the carried deck, up to one deck width of stations.
The first station that touches none ends the approach, even where the road comes back under the
bridge farther on.

A bridge can also name a tunnel in `crosses`. It reads the blocks the tunnel sets and clears from
its solved file, as if the tunnel stood already. The bridge places its supports clear of the tunnel
and asks for no clear height above it. A tunnel that carries a road still counts as a tunnel here.

A road can set blocks off its roadway, such as a wall along its edge, and it saves them in its
solved file. When that file is in this extension's [format](formats.md), a bridge that names
the road reads them from it and keeps its supports, their caps and their footings clear of them as
if they stood already, so it places each support where it would once the road is built. It goes by
what the road places a block as and not by the block itself: a wall of stone or of logs is kept
clear like any other, and only what the road places as ground is ground. A support can stand under
such a block where it could stand under the roadway. A support doesn't stand on what a crossed
element built, also where the block is one that is natural ground elsewhere. Rock bears where it is
three blocks deep, so one or two blocks of it on top of a crossed wall hold up nothing, and the
solve then names the road. Changing the road's file solves the bridge again. A road that is taken
out of the design has to leave `crosses` as well, and the next solve then places the supports
without it. Of an element whose file can't be read this way, the bridge knows the roadway, and
whatever stands in the world.

A host whose width is more than its lanes, such as a street with sidewalks or a median, saves the
lanes, so that [lamps and signs](#parts-that-face-the-road) know which columns to keep clear and
which way to face. They go in its `solved` member, a data file in [this format](formats.md), as
for [its slot points](#the-slot-points-of-another-host). The lanes are world columns, each at the
height of the block that traffic drives on:

```java
var line = new SolvedLine(stations, 0, stations - 1, sweep, points, List.of());
ByteBuffer solved =
    SolvedWriter.write(1, inputs, formation, SolvedWriter.withLanes(line, columns), cells);
```

`columns` is a `Set<Position>` of every column of the lanes, in any order, with one height for each.
An empty set says that the host has no lanes, as of a towpath. A line that was not given any says
nothing about them: beside its line the whole `width` about it is roadway, as of a host with no such
file, and at its slots the deck that the file lays, or the carried boxes where it has any. A host
that passes over itself at another height has two heights in a column. It can't save its lanes, and
its whole width is then roadway.

A slot follows a section of the sweep wherever a key has that section. A road that lays its deck cell
by cell has none, so its slot is `new Slot(name, across, up, every)`, which follows no section, with
the places that the road works out itself. A slot that has no place left, as of a road that a
crossing took the whole width of, is such a slot with an empty list of points. It keeps its name, so
`fixtures` says that it has no places. The line of such a road may have no key with sections, and the
lowerer then lays nothing along it.

Only what stands beside or over traffic reads the lanes. A bridge with the host in `crosses` keeps
its whole width free, lanes or none, and `carries` takes the whole deck. A structure that carries an
element, such as a bridge, saves no lanes of its own, so at its slots the carried deck counts whole,
whatever lanes the road on it has.

### Declaring the reads

The kind of the reading element names its host with a member of type `ELEMENT` or `ELEMENTS`
and declares a `Read.OfDigest` through that member. The declaration orders the solves, so
`ae solve --stale` solves the host first, and it lets the reader call `digestOf` for the host.
A solver can read only the elements that its target names directly.

The declaration does not make the reader's saved solution stale when the host changes. The
reader has to do that itself: its solver saves the digest that `digestOf` gives for the host in
its payload, and its lowerer compares the saved digest with `digestOf` and refuses with
`stale_solution` when they differ. [How staleness flows](#how-staleness-flows) says which edits
reach a reader, and which reads a kind [must not add](#reads-a-kind-must-not-add).

`Host.read` refuses an element that has no `line`, fewer than two or more than 1,024
corners, no `radius` member, a number of radii other than one for each inner corner, no odd
`width`, a line longer than a [structure's may be](#a-structures-line-and-stretch), a line that
cannot be laid or that folds back on itself, a width that cannot be laid around the line's turns, or
a stretch from one corner that the line passes through to the next, such as arcs in a row, that
passes over itself two blocks or more higher or lower. Where two such stretches cross, the line is
read, and its deck has both heights there. It also refuses a corner outside the
assembly and a width wider than the assembly. It does not apply a host's own limits, such as a
steepest grade. A structure that carries the host applies its own, as
[below](#a-structures-line-and-stretch).

### What a carried kind declares

A host says where its deck stands on nothing, and a structure that carries it claims that stretch.
Where no element claims a cell of it, `ae plan` reports `AE4173` at the host, with the cells and one
finding for each stretch: `No element carries this span of road: stations 31 to 33`. The Engine
still writes that plan, and marks it as blocking. The
[stand-in road](#the-stand-in-road) does the following, and a road of another component has to do
the same.

* Each station of its line either stands on the ground, and then has rows in the host's formation,
  or is part of a span. There is no third state.
* A column of the deck belongs to the station of the whole line nearest to it in plan, the earlier
  one when two are as near, and has that station's height. The columns are those of
  `Line.cells(width)`. The formation, the spans and the claims of structures all use this rule, so
  a structure from one station to another claims exactly the columns of a span over those stations.
* A host refuses a line that comes back within its width of itself at another height.
* The host's own deck has one block in each column, at the height of the station nearest to it. A
  host refuses a line on which its sweep would lay the deck at another height, as the stand-in does
  for a climb on a slant.
* The lowerer returns `Form.Span(box, label)` for boxes that hold exactly the columns of the
  stations that do not stand, each at its height, and no column of a station that does. A box holds
  the block at that height and none above or below it.
* The label names one unbroken stretch by its first and last station, `stations 31 to 33` or
  `station 5`, and every box of the stretch has it. The Engine prints it after its message and
  makes one finding for each label.
* The solver decides where the host stands and saves the stretches in its solved file. The lowerer
  lays them and reads no block of the world. The solver takes natural blocks for ground and passes
  over built ones, so that what holds the deck up is not taken for ground. A built block is told
  from natural ground by its block id alone, so the kit of a structure should hold no natural block.
* A span sets no block. The host sets its own deck, and a box without a cell of that deck is
  `AE4174`.

A structure built with the library declares nothing of its own. Its solver saves
`TypeLayout.carried()`, the columns of its stretch at their heights and as deep as the deck it was
given, and `StructureForms` returns a `Form.Carrier` for each box, with the element that `carries`
names. A bridge, a wall and a tunnel claim alike.

What the Engine and these rules do not cover:

* Two structures that claim one stretch give the warning `AE4175`, which does not stop a plan. Two
  carriers that overlap by half of the shorter one or less give none.
* The Engine judges no span of an element that a pending or failed element names, so the plan
  reports that element's own finding and not the span.
* A structure whose blocks replace the natural ground under a station that stands leaves it
  standing, since the host [keeps what it found there](#the-stand-in-road). A station that is new to
  the host and finds a structure where its ground was hangs. A structure that carries this host and
  whose stretch holds the station claims it once it is solved again. Any other, such as a pipe on a
  path of its own that goes down through the ground beside the road, leaves the host with `AE4173`
  there.
  The designer then moves that structure, gives the station a carrier, or downgrades the finding at
  the host with a reason, as in `downgrade road { code = "AE4173" reason = "..." }`. The block
  waives the finding for every stretch of the host, one whose carrier is deleted later included.
* A column has one height even where the line passes over itself, so neither a span nor a claim
  could name the other deck there. That is why a host refuses such a line.

An earthwork that fits a host has to read past the host's built deck, so the host claims its deck
cells in its formation, as Earthworks'
[claims](https://github.com/AssemblyEngineers/assembly-earthworks/blob/main/docs/reference.md#claim-the-cells-a-structure-holds)
describe. A road component does five things:

* It keeps the block that each cell of its deck held before it, with Earthworks' `GroundHistory`,
  in its own store, and adds the claims to its formation with `addClaimsTo`.
* It gives back the ground of the cells it no longer covers, which its lowerer writes over the
  block that stands there and no other.
* It writes each cell of its deck over no block but the one its solve saw there, where it keeps
  such a record of it.
* It judges whether a station stands by what it found there first. For a column that it held at
  its last accepted solve it takes the ground it found then, and it reads only a new column from
  the world. Both of the others change the ground under it: an earthwork that fits it fills there,
  which would make a hanging station stand, and the abutment of a bridge that carries it takes the
  ground there, which would make a standing one hang. Judged from the world alone, the fill creeps
  on until no earthwork can be solved, and a carried bridge cannot be made shorter in one plan.
* Where its deck covers the lower half of a plant of two blocks, it takes the upper half too. It
  hands `GroundHistory` the list of those plants as blocks it may replace, writes air in the upper
  half and clears that cell in its plan, since a history refuses to take half of a plant. Where the
  deck covers the upper half, the lower one is in the ground that an earthwork fills, which the
  road cannot have recorded as air. The stand-in road stops there, and the road has to be raised
  or lowered.

Every kind of structure that carries the road reads its claims too. A cell of the carried deck
that the road claims to hold reads as the road's block and as no ground, whatever stands there:
rock that the road has yet to cut, the deck it has laid, or a deck of stone. So neither a support
nor the structure's formation takes it for ground, and a structure solved before its road is built
solves the same once the road stands. The footing of a support beside the road can reach under the
deck's outer columns, and up to the deck where the ground is close under it, and the road's own
block there is nothing built in its way. Of a cell that the road does not claim to hold, the world
decides. The stand-in road claims no cell where somebody had built, so their block stays in the
way. What the road asks an earthwork to fill or cut beside its deck is not read ahead: a structure
sees it once the earthwork has been applied.

A kind built on `StructureSolver` reads held cells this way with nothing to write. One that calls
the public `SupportWorld.of` itself does not get all of it. From `problem.world()` it reads what
stands in a cell now, and from the world that `StructureSolver` hands it, it reads no ground there
but takes the road's block for one in its way. Its `owned` has to answer for the cells that the road
claims, which `Host.claimed` gives.

### The stand-in road

No road component exists yet, so the tests use their own, [`tests/road`](../tests/road/), with the
component id `roadfixture` and one kind, `road`. It is installed only in the offline
fixture world and is never published. It requires `urban_infrastructure` for `SteppedHeights`.

It keeps `line`, `radius`, `width`, `fill`, `kit` and two solved members that one solve gives. The
`formation` is in Earthworks' format, which an earthwork reads when it lists the road in `fits`.
`solved` says what the two were solved from, since that format has room for neither: a version
byte, 3, the digest of the road's own members and the digest of the kit's bytes. After them come the
stretches that stand on nothing, with their boxes, and the cells to clear, as
[`SolvedFrom`](../tests/road/engine/src/main/java/fixture/road/SolvedFrom.java) lays them out. The
lowerer returns a span for each box, as [above](#what-a-carried-kind-declares), and a removal for
each cell.

With the optional member `street = yes` the road is a street: it lays its deck cell by cell, so it
also takes a climb on a slant, and saves in `solved`, in [this repository's
format](formats.md), those cells and as its lanes the columns of its surface. Its kit draws the
walks and the median as edge. It returns no spans. With `street = taken` a crossing took the whole
width: it lays no block, pins no ground, and saves no lane and a slot `lamps` with no place. With
`street = raised` its walks and median have a second block, and it saves the slots `lamps_left` and
`lamps_right` along its walks, which follow no section. With `crossed = [first, last]` another road
wins those stations, and a street lays nothing there.

It owns its deck, drawn from the kit's section `deck_` and the width, such as `deck_3`, so a
structure that carries it builds only underneath. The deck is one walked sweep, except on a road
that climbs or falls beside a corner that it rounds. There each column is laid as a cell of its
own at the height of its nearest station, since a sweep can give a column that of another. The
paint `deck` is the surface and every other paint an edge. The section has to be one block thick
under the whole width, and its blocks are not turned with the line. The fixture world's
[road kit](../fixture/bay/data/kits/road.aekit) draws gray concrete with a smooth stone edge on each
side.

A station stands on the ground when the highest rock or soil block under the center of the deck
has at most 2 cells between it and the deck, or as many as `fill` says, and is at most 8 blocks above
the deck's surface. The road keeps that block's height for the center of each station in
`data/stores/roadfixture/<name>/stations.tops`, and uses it again for as long as it holds the
column. So ground that somebody digs or raises there by hand goes unnoticed until the file is
deleted and the road solved by name. At the stations that stand the formation pins the block directly under the deck across the whole
width, with 9 clear cells above it for the deck and 8 blocks over it. It asks for nothing
elsewhere.

The lowerer refuses with `stale_solution` once the road's own members or the bytes of its kit differ
from those in `solved`, so `ae plan` reports the road as needing a solve and `ae solve --stale`
gives one. It refuses with the same word for members or a kit that no deck can be laid from, since
the Engine runs no solver while the lowerer refuses in other words, and the solve then gives the
reason. A deck that lowers but that the Engine finds fault with, such as one with cells outside the
assembly, also stops the solve, with the Engine's finding instead of the road's reason. Blocks of the
road's own that are left floating are only the warning `AE4091`, which does not stop it.

The road does not tie its formation to its solved file as a structure does, so a formation put back
from another solve goes unnoticed, and a real host has to tie the two.

The road claims every cell of its deck in its formation. It keeps what those cells held in
`data/stores/roadfixture/<name>/ground.aeground`, which is bound to `solved`, so it reads the
protections, and a change of the assembly's height stops it. It gives no ground back, so it
stops a solve that would have to.

The road's solve stops, with the reason and the member at fault, when:

* the line has fewer than two or more than 1,024 corners, a corner lies outside the assembly, or two
  corners in a row share a column
* there is not one radius for each inner corner, or a radius is below 0 or above 33554432
* the line is more than 65,536 blocks long, counted along x and z
* the width is even, below 3, above 65 or wider than the assembly
* the line or a deck of that width cannot be laid, the line folds back on itself, or the deck
  leaves the assembly
* a run is steeper than 1 in 6
* a climbing run is on a slant instead of along x or z
* a climb comes within half the deck width of a sharp turn
* no heights keep the deck's steps to one block, which a larger radius, a narrower deck or less
  grade helps with
* the road comes back within its width of itself at another height
* the kit has no section `deck_` and the width, or that section is not one block thick under the
  whole width
* the ground under it was not captured

The limits on a slant and a sharp turn exist because one sweep gives each column the height of a
station beside it. Without them some columns of the deck would get two blocks.

## A structure's line and stretch

A structure follows a line of its own or the line of the element it carries, and covers a stretch
of it from a first to a last station. `StructureLine` and `KeepOut` in
`urban_infrastructure.authoring` apply these rules. A [bridge](#bridges) and the
[test structure](#the-test-structure) take these members.

| Member | Type | Meaning |
| --- | --- | --- |
| `path` | Positions | The corners of a line of its own, with their heights |
| `radius` | Integers | For `path`: one radius for each inner corner, from 0 (sharp) to 33554432. Left out, every corner is sharp |
| `carries` | Element | The host whose line it follows |
| `from`, `to` | Integer | For `carries`: the first and last station, counted from the start of the host's line. Left out, they are 0 and the host's last station |
| `from_at`, `to_at` | Position | For `carries`: the same two ends as a position `[x, y, z]` each, [resolved to a station](#ends-given-as-positions) at every solve |
| `max_grade` | Number | The steepest a run may be, 1/6 when left out. 0 is a level line, and below 0 is refused |
| `keep` | Records of `box` | Boxes the structure may not touch |

* Exactly one of `path` and `carries` is given. `from`, `to`, `from_at` or `to_at` beside `path` is
  refused, since a structure on its own path covers all of it, and so is `radius` beside `carries`,
  since a carried line has the radii of its host.
* A `path` has from 2 to 1,024 corners, all inside the assembly, and no two in a row in one column.
  Its stations and heights follow [the rules for a host](#members-of-a-host), and the structure
  covers all of them.
* A line, the structure's own or its host's, is at most 1,048,575 blocks long, each leg measured
  along x and along z, which is what a [solved file](formats.md#limits) holds.
* A carried line is the whole line of the host, however short the stretch. The first station is
  below the last, both on the line. A reversed pair is refused and not swapped.
* A run lies between two neighboring corners, and its grade is its rise or fall over its number of
  stations. A run steeper than `max_grade`, with two neighboring stations in the stretch, stops the
  solve. The grades are compared exactly, and they are those of the line as drawn, not of its
  [placed steps](#steps-of-a-climbing-line).
* A deck may not step two blocks or more between two columns that share a side, or, for a bridge with
  `max_step`, more than that. It is checked twice, along the line and then in the cells the Engine
  gives the deck.
* The first check is made before anything is laid. The kind of the structure gives the deck's
  width, as offsets across the line, so it asks for this check.
  * A column has the height of the nearest station in plan, the earlier one when two are as near,
    among the stations of the stretch and a margin on either side. The margin is as long as the
    deck is wide, or as long as the larger offset where that is more. The column counts when its
    station is in the stretch.
  * A station is looked for no farther along x or z than the larger offset, one block more for a
    column that lies that far out. No station outside that window gives a column its height.
  * Near another pass of the same line, within the deck's reach, a column of that pass can count
    at the stretch's height. A step can then be reported that the stretch alone does not have, or
    named at another station.
  * The columns are the band of the whole line, so where another pass of a host runs nearer to a
    column than the stretch does, the column can fall outside the offsets and is not part of the
    deck.
  * A line that runs straight along x or z, no steeper than 1 in 1, has no step at any width.
    Slants, curves and sharp corners can. A deck that passes over or directly beside itself two or
    more blocks higher or lower is refused when both passes are in the stretch.
* The second check takes the highest cell of each column. Beside a slant or a sharp corner the
  Engine can give a column the height of another station than the nearest one, so this can stop a
  deck that the first check passed. The stop names the two cells and the station nearest the
  first.
* A structure may not touch a box of its `keep` or one that a protection covers. The stop is for the
  first it meets, those of `keep` first in written order. Each kind asks this of its own cells.

### Ends given as positions

`from` and `to` count stations from the start of the host's line, so an edit that lengthens or
shortens the host before a structure moves the structure along it. `from_at` and `to_at` name places
instead, and the structure stays over the same ground. The rule is the same for every kind of
element that has `carries`: each kind of structure and [fixtures](#fixtures).

```
bridge crossing {
  carries = road
  from_at = [36, 64, 8]
  to_at = [50, 64, 8]
}
```

* Every solve resolves each position to the station nearest to it along the ground, by the station's
  cell on the line. A tie goes to the smaller difference in height, then to the lower station.
* A position more than 16 blocks along the ground from its nearest station stops the solve, with the
  member, the position, the host and the distance, and a box at the position. A position that far off
  names a place that the line does not pass any more. Its height never stops the solve.
* One end is a station or a position, so `from` beside `from_at` is refused, and so is `to` beside
  `to_at`. One end can be a station and the other a position, and an end left out is the end of the
  host's line.
* The first end has to resolve to a lower station than the last. Where it does not, the stop names
  both stations.
* The summary of a solve names the station each position resolved to.
* Where a road passes over itself, stations are the sure way to say which pass you mean. A position
  there can stand for the other pass without a stop: the tools take it from the line as drawn, and
  the solve looks for it on the line with its [steps](#steps-of-a-climbing-line) placed.
* A position is a list of three integers, so a list of any other length stops the solve.

What is saved holds the stations, not the positions, and it is stale once the host or a member of
the element changes. So a position that is moved within one station asks for a new solve too.

### Steps of a climbing line

A line may curve and climb at once. Its path is laid level, and the deck climbs a whole block at
chosen stations. Where the even grade already keeps every two columns that share a side within one
block, the stations have its heights. Beside a curve, a sharp corner or a slant the columns of
stations some way apart share a side, and the even grade can step two blocks between them. Each
station then takes a height as close to the even grade as that rule lets it, the two ends of the
line keep theirs, and a run that climbs does not fall on the way. Where the line only climbs, its
level runs do not fall either, and where it only falls they do not rise, if heights allow that. A
level run between a climb and a fall is held to neither.

* For a bridge or a wall with `max_step`, read that many blocks where this rule says one.
* Which columns count depends on the deck. A road laid cell by cell gives each column its nearest
  station. A bridge that carries a road takes the road's heights and places nothing.
* A bridge with a deck of its own holds the columns of its nearest stations to the rule, and also
  the surface of its deck as the Engine lays it, with the columns it fills beside a bend. What the
  deck's section draws above the surface, such as a wall, counts here, so a deck of its own can
  have its steps at other stations than a road on the same line.
* A wall whose top is set from its line, by `top = line` or `top_height`, holds the columns under
  its top to the rule, as wide as the wall is thick. A wall that carries a road places nothing: each
  of its columns takes the height of the road's station nearest to it, as the road's own do, also
  where the wall is thicker than the road is wide.
* Columns whose stations are at most twice the deck's width apart are on one pass of the line. So
  are columns farther apart when the line turns at one corner at most between their stations, as
  inside a sharp turn, and those are held where heights allow it. A line that passes over itself
  is refused as before.
* Where no heights keep the rule the solve stops, names the two cells and says to climb over a
  longer run, turn less sharply or narrow the deck, for a wall to make it thinner.
* Where two stations of different heights share a column at the edge of a turn, the column keeps
  the lower deck and its parapet is 2 blocks tall.
* The parapet's slot keeps the height of its station. On the inside of a turn some of its places
  lie in the top block of the deck and not on it, where a higher station lies over that column.
* A deck one block thick that steps shares only edges between one level and the next, and the Engine
  holds a block by its faces. A bridge's own parapets join its levels. A carried deck has nothing
  like them, so a bridge looks for each stretch of it, the blocks that faces join, that has no
  block of the bridge against it and no ground. Ground here is rock or soil that a support bears on,
  with four more blocks of it under it, none of them the deck. So a walkway or a planter of stone or
  grass hung on the bridge does not count, and neither does a natural ledge four blocks thick or
  less. At each step beside such a stretch it fills the column of the higher block down to the lower
  one, under the deck, with the block of the cap of the first support that has one, or else of the
  first support, built guide or abutment. What else is put on the deck or beside it, such as a torch, a
  fence, snow or a house, changes none of these blocks. A leg with `bearing = none` that ends in
  the air holds nothing. The bridge sets no such block where the host's formation asks for ground.
  Where a stretch still hangs free and no block of the world that stays is against it, because a
  keep box, a protection, water or the clear height over a road or water is in the way of those
  blocks, the solve stops and names its stations, with `clear_over_road` or `clear_over_water`
  where that is what is in the way. A type with no block to fill a step with stops in the same way.

`max_grade` is judged on the line as drawn, and the placed steps can lie closer together than that.
The table says how far a station of a bridge with its own deck can lie from the even grade, in
blocks. It was measured with `std_piers` on lines with one corner of 90 degrees or an S of two,
sharp and with radii 1 to 32, turning either way, rising and falling. The decks were 1 to 33 wide,
bare and with a wall over each edge, and the decks of the shipped kits, 5 to 9 wide.

| Grade | 9 wide | 15 wide | 25 wide | 33 wide | Built |
| --- | --- | --- | --- | --- | --- |
| 1 in 8 | 0.5 | 0.9 | 1.5 | 2.0 | Every one |
| 1 in 6 | 0.7 | 1.2 | 2.0 | 2.6 | Every one |
| 1 in 4 | 1.0 | 2.0 | 3.1 | 4.1 | Every one |
| 1 in 3 | 2.8 | 4.2 | 5.4 | 6.5 | Every one |
| 1 in 2 | 7.5 | 9.0 | 10.5 | 10.0 | Every one up to 25 wide. 27 to 33 wide stop on some rounded corners |

Half a block is rounding. At 1 in 6 a deck up to 5 wide stays within it, and a 9-wide one does on a
corner of radius 6 or more. Other kinds of support, longer chains of turns and turns of other
angles are held to the same rule and the same check, and were not measured.

Each stop gives its reason, a box and, where one is at fault, the member and its entry. A line or a
deck that cannot be laid is traced to one corner, or two neighboring ones, that fail by themselves.
Where none does, the stop says so of the line.

### Structures that meet on one road

Bridges, tunnels and walls that carry one element can follow each other along it, one ending at a
station and the next starting at the station after. On a slanted or curved line the cross sections
of two stations in a row reach some of the same columns, so each column near the joint goes to one
of the two structures: the one whose station lies nearest, and the one with the lower stations where
both are as near. Neither sets, clears or takes up a block in a column of the other, and its supports
do not count what the other built there. Along x or z the joint is straight across the line.

A bridge at a joint is judged by the columns that it keeps. A support needs half of its columns to
stand, and the solve stops where it has fewer. One with none left falls away, where the neighbor
holds the deck so that no span is longer than `max_span`. A guide ends where the other's columns
start. A brace or a place of a slot that would put a block or a joint there is left out whole, on
both sides of the bridge alike.

A tunnel beside a bridge or a wall keeps its end face whole. The columns that its cross section
reaches at its end station are the tunnel's, so on a slant the bridge or wall starts a little
further on along one side of the road. Nothing is written in the design for any of this: each
structure finds the other from the road that both carry. One that is
[taken out](#taking-a-structure-out) keeps its columns until its element is deleted.

* On a slant or a curve a joint takes blocks from a bridge's supports and braces. Of the built-in
  types `std_truss` stops most often there, because one of its supports keeps less than half of its
  columns, and `std_arch` now and then. The message names the structure that the bridge meets and
  the stations. Meet on a straight piece along x or z, or take another type.
* Now and then a check of the finished structure stops the solve at such a joint instead: the
  supports of a `std_arch`, or the portal walls of a tunnel beside `std_bents` or just past a tight
  bend.
* A `std_arch` bridge that solves there can still show gaps under its deck near the joint, where a
  post or a part of an abutment had an end in the other's columns.
* Only the columns within 32 blocks of the joint are shared out. A [lock](#locks) takes no part.
* A short structure between two others on a slant or a curve can leave the outer two claiming the
  same cells, since those two are not compared. The solve finishes. With both in one design file,
  the one written later takes the cells, with `AE3006` where the two want different blocks. With the
  two in different files, the plan leaves both out, with `AE3004`. Two covered tunnels with a bridge
  or a wall of two to four stations between them do this most. Give the middle one five stations or
  more.
* A structure cannot take over blocks that another has built. A structure added beside one that
  stands already on a slant or a curve, or a joint moved between two that stand, can stop the solve
  on those blocks, which it takes for somebody's own. [Take the built structures
  out](#taking-a-structure-out) and build both in one plan.

## The members of a structure

Every kind of structure declares the same members, from `StructureMembers` in the Engine part:
those of [its line and stretch](#a-structures-line-and-stretch), with their labels, help, units and
ranges, and these.

| Member | Type | Meaning |
| --- | --- | --- |
| `type` | Element | The [structure type](types.md) the structure is made like. Left out, it is the default that the kind names |
| `kit` | Data file | The kit the structure is built of, such as `"kits/brick.aekit"`. Left out, it is the default that the kind names |
| `section` | Name | A section of the kit, for the kinds that read one |
| `remove` | Word | `yes` [takes the built structure out](#taking-a-structure-out). Left out, it is `no` |
| `solved` | Data file | What the structure's solver saved. The solver writes it |

A [solved file](formats.md) records the digest of the structure's own members, of its type,
of the element it carries and of the kit's bytes, the default type's and the default kit's
included. The lowerer refuses with `missing_solution` when nothing is saved and with
`stale_solution` when one of these has changed, and `ae plan` then reports the structure as needing
a solve. [How staleness flows](#how-staleness-flows) says which edits do that.

A default kit comes from the library of a component, which `ae component add` locks in `world.lock`
along with it. When the default cannot be used, `ae plan` reports `AE2344` at the name of each
element that leaves `kit` out. Its cause is `unlocked_library` when `world.lock` locks no library of
that id, `missing` when the library has no such file and `unreadable_kit` when the kit has findings
of its own. The remedy is a component whose library has the kit, or `kit` written on the element.
A default `type` that no locked library has is `AE2344` too, with the cause `unknown_element`.
`StructureMembers` names the [default type](#the-library) of each kind of structure, and no kind
names one of the [shipped kits](#the-shipped-kits) as its default, apart from the
[bridge](#bridges), the [wall](#walls) and the [test wall and tunnel](#the-test-wall-and-tunnel).

### The test structure

The tests of what every kind shares use a kind of their own, [`tests/structure`](../tests/structure/),
with the component id `structurefixture` and one kind, `test_structure`. It is installed only in the
offline fixture world and is never published. It has the members above, `width`, an odd number
from 1 to 9, and a second solved member, `formation`, in Earthworks' format. Its component
carries a library whose `kits/plain.aekit` is the default of `kit` and whose `test_beam` is the
default of `type`.

Its solver, `deck`, lays the structure's `bridge_type` with the library, on a level bed at the
bottom of the assembly, and runs the [check](#check) on what it lays, with tables of its own for the
few blocks of the test worlds. It keeps no record of what it built, so it gives the check as its own
the cells where the snapshot already shows the block it would set. That is for the test structure
alone: a real kind has to pass its own record. On a path of its own the deck is drawn from the kit's
section that `section` names, or `deck_` and the width, with its surface at the height of the line.
A carried structure has the host's deck and draws none. The solver checks the line for steps before
it lays anything, then the deck's cells as the Engine gives them, and all the cells against `keep`
and the protections. It also stops on an even width or one outside 1 to 9, on a kit with no role
`deck` for a deck of its own and on a structure the Engine cannot plan.

One solve gives the `solved` file and the `formation`, so the component declares authoring API
0.2.19, and it requires `earthworks` for the format. The formation pins the block under the line at
the structure's first and last station, which gives an earthwork that lists the structure in
`fits` ground to meet.

[`fixture/bay/structure.ae`](../fixture/bay/structure.ae) declares four of them. `arc` turns a
rounded corner on its own path and `ramp` climbs on one. `over` carries the whole stand-in road and
`span` a stretch of it, and the two overlap. Both are in one design file, so the later one takes the
cells they share, and the plan warns of that on each (`AE3006`). `arc` and `over` leave `kit` out,
and the other two name `data/kits/brick.aekit`. `span` names a type that the file declares and the
others leave `type` out.

`planTest` also lowers the Engine's own `arch` fixture, written as a `bridge_type`, and compares it
cell by cell, and a type with three guides, braces and two slots on a straight line, a curve and a
climb on slants.

### The test wall and tunnel

[`tests/wall_tunnel`](../tests/wall_tunnel/) takes the other two kinds of type. Its component is
`walltunnelfixture`, installed only in the fixture world, with the kinds `test_wall` and
`test_tunnel`. Both have the members above, default to the plain stone kit and to the default type of
their kind, and place nothing of their own choosing. They lay the type along the whole line.

The wall is [solved the shared way](#solving-a-kind-of-structure), so it runs the
[check](#check), keeps what it built over and has a second solved member, `formation`. Its ground is
a stand-in: a bed at the bottom of the assembly, with a surface level at the member `ground`, or at
the bed without one, that falls away behind both ends. With `terrain = real` it stands on the ground
of the world: it bears on the highest rock of a column and follows the highest rock or soil. A wall
also has `top`, which replaces that of its type.

The test tunnel's solver takes its clear width from the type or from what the structure carries. The
built-in tunnel types give no `clear_width`, so with one of them it needs `carries`. It does not run
the [check](#check) and keeps no record of what it built. `planTest` plans a tunnel
whose portals a kit section draws and one with lights along both walls, in
[`tests/fixture_tunnels.py`](../tests/fixture_tunnels.py), and expects no finding.

## Taking a structure out

Deleting an element from the design leaves its blocks in the world. Every kind of structure and
[fixtures](#fixtures) have the member `remove`, "Take out" in Studio, which gives the ground back
first. Take a built structure out in this order:

1. Write `remove = yes` on the element. Keep the element, its solved files and its store.
2. Run `ae solve --stale`. The structure lays nothing, and its summary says how many blocks go
   back. An earthwork that lists it in `fits` is solved in the same run.
3. Plan, read the plan and apply it.
4. Run `ae solve --stale` and `ae plan` once more, before you design anything new in the place.
   The plan writes nothing.
5. Delete the element, take its name out of every `fits`, and delete
   `data/solved/<name>.solved`, `data/solved/<name>.formation` and
   `data/stores/urban_infrastructure/<name>/`.
6. Where the element met another
   [structure of its road](#structures-that-meet-on-one-road) end to end, run `ae solve --stale`
   once more, then plan and apply. The other one kept off the columns at the joint while the element
   was declared, and takes them now.

A plan that leaves out an element whose blocks still stand is blocked with `AE5009`, which says to
set `remove = yes`. To delete the element and leave its blocks on purpose, write
`downgrade <name> { code = "AE5009" reason = "..." }`. While a receipt of the world is not merged
into the ownership index, and where a block equals the one that a take-out puts back, the Engine
cannot tell that a block is gone and may still give the finding after a take-out.

A take-out gives back each cell as a move gives back the ground where a structure stood: the ground,
the water and the plants that the store holds. What a move does not bring back stays away, such as a
[felled tree, a cut leaf or a plant cleared from over a deck](#trees-plants-and-the-ground-under-a-bridge)
that no earthwork felled. A block that somebody built since in a cell of the structure stops the
solve, which names it. Blocks beside the structure stay, and the summary tells what would lose its
hold. A solve without the store, or with that of another element, stops: what was there before is
never guessed. A structure that was never built writes nothing.

Water that flows into a cell which the structure kept empty, as in an open lock or a weir, stops
nothing: the take-out writes what was there before, a source of water too, however often it is solved before its
plan is applied. Where that was air, the water may run there again, as it did
before the structure. A source that somebody set in such a cell stops the solve.

A [weir](#weirs) comes out in the same way, also after its water has run. One with `dam` comes out on
its own: the dam closes its opening when it is solved again, in the same `ae solve --stale`. A dam
with a spillway does not come out on its own, since the weir stops and says so. Set `remove = yes` on
both.

Where an earthwork digs the water beside a weir, the earthwork can stop the take-out.

* Two waters that only the weir keeps apart may not share a bank without it. Move one of them in the
  same solve.
* After water has run, an earthwork that keeps the shore can stop at the bed it has to set. Where
  the take-out moves a bank between two dug channels, `shoreline = change` can let it through.
* A dam remembers the blocks it left out for its spillway. It can close that opening over running
  water. If the dam would also move or grow into water outside the opening, close the opening first,
  apply the plan, then change the dam.

The take-out clears running water over the first sources of a dug lower channel. Where the bank
stays in place this can finish in one plan, with or without `shoreline = change`. Where the lower
channel moves back, the first plan can leave the old fall clear for the earthwork to line the bank.
Apply it, let the old flow drain, capture again and solve. Apply the lining if the next plan lays
it, then solve again. The plan after that writes nothing.

A take-out reads the element's members and its store, and neither its type, its kit nor its line.
A conduit's take-out also checks the receipts for its blocks in other conduits' passages and
linings. If the summary names a conduit that still needs them, keep the element with
`remove = yes`, its solved files and its store while that conduit stands. This also applies where
the two have since parted.
`ae` itself still reads the whole design, and refuses it where `type` or `kit` names something that
is gone or cannot be read. Delete that line, and the take-out runs without it.

Fixtures whose carried structure has `remove = yes` lay nothing and give back what they built, so
one `ae solve --stale` and one plan take out a bridge with its lamps. Delete them together with the
structure, since they name it in `carries`. A structure that carries a road with `remove = yes`
stops until it is taken out too. A lock's take-out leaves the blocks that a part of another kind
built in its gate slots.

Setting `remove` back to `no`, before the plan is applied or after it, builds the structure as it is
designed.

Two structures that set the same cells in one plan, which warns of them with `AE3006`, cannot be
taken out this way. Once it is applied, the one that lost cells to the other stops at every solve,
with `remove = yes` too. Roll that plan back and move one of them. Built one after the other, the
second stops before it takes a cell of the first.

A road that stays while the bridge or tunnel that carries it is taken out stands on nothing, so the
plan is blocked with `AE4173` at the road. Write
`downgrade road { code = "AE4173" reason = "..." }`, then plan and apply. The road's blocks get no
write, and in a tunnel the rock comes back over them. Change the road, set `remove` back to `no`,
delete the downgrade, and the carrier is built on the road as it then stands. The downgrade covers the
whole road, so no finding tells of a second carrier of the same road that is lost in the meantime.
Look at the road's other spans before you write it, and read a plan without it at the end. The checks
do this with
[the stand-in road](#the-stand-in-road), which can be widened and cannot be moved once it is built.
Whether another road can be moved is up to the component that lays it.

### Fixtures deleted while they stand

Take lamps out before you delete them. Where they are deleted already and their blocks stand,
`ae plan` names them with `AE5009`. Another solve can stop at those blocks without saying which
element built them. A tunnel with lamps in its bore becomes stale, and its solve stops
with `This block changed since the Saved solution was accepted`. An earthwork that had them in
`fits` solves around them.

Where you can bring back their solved files and store, from version control for instance:

1. Write the element into the design again as it was, with `remove = yes`, and name it in `fits`
   again.
2. Bring back `data/solved/<name>.solved`, `data/solved/<name>.formation` and
   `data/stores/urban_infrastructure/<name>/`.
3. Go on from step 2 above.

Both the solved files and the store are needed. Without them the take-out has nothing to give back,
and the blocks stay. In that case leave the element deleted:

1. Break its blocks in the world and take a new snapshot.
2. Run `ae solve --stale`.
3. `ae plan` still gives `AE5009` where a broken block left what a take-out would have put there.
   Add `downgrade <name> { code = "AE5009" reason = "..." }`, plan and apply, then delete that line.

## Bridges

A `bridge` is a deck on supports, along a path of its own or under the line of the element it
carries. It takes [the members of a structure](#the-members-of-a-structure) and these.

| Member | Type | Meaning |
| --- | --- | --- |
| `width` | Integer | For `path`: the width of the deck, an odd number from 1 to 33. It may be left out when `section` draws the deck |
| `span` | Integer | The stations from one repeated support to the next, 1 or more, in place of the type's `every`. Only a type with a repeated support takes it, so `std_beam` does not |
| `crosses` | Elements | Roads with the [members of a host](#members-of-a-host) and tunnels that the bridge passes over |
| `beside` | Elements | Bridges that [stand next to this one](#bridges-beside-each-other). This one is solved after them and gives way |
| `in_water` | Word | `no`, the default, or `yes`: whether legs, footings and abutments may stand in water |
| `gaps` | Records | Stretches of stations where the bridge builds no deck, each with `from` and `to`, both counted in, such as `gaps = [{ from = 10 to = 12 }]`. Stations are the line's, as for `from` and `to` of a bridge. Not with `carries` |
| `max_step` | Integer | The most blocks the deck may step between two columns that share a side, 1 to 384, 1 by default |
| `formation` | Data file | What the solver saved for earthworks, in Earthworks' format. The solver writes it |

`type` is any bridge type, `std_piers` by default: one of the seven that ship, or one the assembly
has, such as [a copy](#copy-a-type) of one. A wall or tunnel type stops the solve. No shipped type
has markings, so no part of a bridge takes the `overlay` role. `kit` left out is the shipped plain
stone.

A `settings urban_infrastructure` block takes `clear_over_road` (4) and `clear_over_water` (6), the
blocks that stay clear over a road and over water across its full width. The Engine shows editors
their range of 0 to 64 and does not enforce it, so a bridge's solver stops on a value outside it. 0
asks for no room.

On its own path the bridge builds its deck from the kit's section that `section` names, or `deck_`
and the width, so plain stone draws widths 5, 7 and 9. A section has to be as wide as `width` where
both are given. A bridge that carries an element builds no deck and sets no cell of it, takes
neither `width` nor `section`, and carries at most 33 blocks of width. It claims the deck along its
stretch as [a carried kind declares](#what-a-carried-kind-declares), so the element's spans there
are carried.

The solver places the supports with [`Supports`](#where-a-support-can-stand), lays the type over the
ground they found, and runs the [check](#check) on the cells the Engine gives. A support that
cannot stand where the type wants it is moved or left out, and the review says which and why, after
the number of spans and the longest one. One that water keeps out
[stops the solve](#supports-in-water) instead. A support whose cap rests on rock that takes every
leg stands, and counts as placed. So does one at a fixed place, such as a springing or a bearing,
whose legs are all in the ground: it stays there, and the review lists it as left out. A bridge with
no layout stops with the reason, a box and, where one is at fault, the member, and nothing is
written.

[Why a solve stops](#why-a-solve-stops) gives the reason for each stop. A station where natural
ground lies directly under every column of the deck is held by the ground. `max_span` counts it as it
counts a support, and a repeated support wanted there is left out where it cannot stand. The deck is
taken as drawn without its gaps, so this goes for a gap over ground at the deck's height too. A
repeated support is left out in the same way, and `max_span` counts its place, where the ground lies
directly under the deck in every column of the support's own legs, however far the deck reaches past
that ground. A bridge on its own path and a carried road are treated alike. Where the whole deck
lies on the ground at every station of a carried stretch there is nothing to bridge, and the review
says so.

A deck with `gaps` is not drawn there. Each column of the deck belongs to one station: the earliest
station whose own cell it holds, or else the station nearest, along the line, to the closest point of
the line, the earlier of two that are as near. A gap takes the columns of its stations and no others,
so its ends run square to the line on a slant or a bend too, and the same rule decides where a line
bends tighter than the deck is wide or passes over itself. On a slant a single station between two
gaps can be a scatter of blocks that nothing holds, which stops the solve at `nothing_floats`.
Supports and abutments stand where they would without the gap, also under a gap over an end of the
line, and a guide or brace of the type is laid as usual. A brace that ends on the deck in a gap
reaches nothing and stops the solve at `braces_reach_both_ends`.

A bridge declares a box: the columns of its line or stretch, widened by how far its deck, guides,
braces, supports and footings reach, and inside a sharp bend as far as those lie from the stretch,
from the bottom of the world to 8 blocks over the highest of these, within the assembly. The solver
reads no block outside it but where it follows a tree that reaches past it, looks at where water
under it would run to, or looks up what it recorded in a column, which it reads from the bottom of
the world to the top. The check refuses a cell outside it that the bridge sets, and allows one that
the plan clears, as part of a tree or a plant or as natural ground or a plant left on nothing, or
gives back where the bridge stood before. Besides what the check holds it to, a bridge stops on:

* a line of fewer than 2 stations
* a deck too wide for a bend of its line, with the corner and the member that gives the line
* an abutment in a roadway that `crosses` names, or in the clear height over it
* a `clear_over_road` or `clear_over_water` outside 0 to 64
* leaves or vines in its way whose trunk the snapshot does not hold, and a tree that cannot be
  felled without leaving a block on nothing
* logs in its way that [no grown leaf touches](#trees-plants-and-the-ground-under-a-bridge)
* a carried deck that lies on blocks of the bridge's own, as when a bridge that stands on its own
  path comes to carry a road on the same line. Roll back or move the bridge first, then let it
  carry the road
* water in a cell of anything but a leg, a footing or an abutment, and in those too unless
  `in_water = yes`
* a cell of anything but those that the game would fill from the water beside it
* a water source that the plan would make where there was none, and that could
  [pour out](#supports-in-water)
* a block under water that falls or flows, which would
  [turn it onto dry ground](#supports-in-water)

### The underside of a deck

A deck is often one block thick, so from below it shows its surface, with any markings. A type with
`underside` covers it from below with a role of the kit, `underside_deep` blocks deep, 1 by default.
Copy a type into a design file of the assembly and add the two fields, then name the copy in the
bridge:

```text
bridge_type lined_piers {
  underside = beam
  underside_deep = 2
  guides = [
    { name = edge side = both }
  ]
  supports = [
    { part = pier every = 8 footing = footing }
  ]
  slots = [
    { name = parapet follows = edge up = 1 }
  ]
}

bridge viaduct_bridge {
  carries = viaduct
  type = lined_piers
}
```

The underside follows the deck under it, also where the deck of one road is wider than that of the
next. Supports, caps, abutments and what a type hangs from its soffit move down by its depth, and the
clearance over a road or water counts the added blocks, so a bridge with little room below may need a
higher line. A built bridge that gets the setting plans the new layer and what moves for it, and
taking the setting out gives back what stood before. Of the shipped types only `std_flared` has an
underside. [docs/types.md](types.md#undersides) has the rules.

### The top of a support

A support can end flat under the deck, carry a crosshead or have a shaped top of its own. The
crosshead is the support's `cap`, a beam across the whole deck, as in `std_bents`. A shaped top is
a list of steps in the type's `heads`, laid from the top of the support down. Seen along the line:

```text
 plain column      crosshead       shaped top

  =========        =========        =========    deck
     |||           CCCCCCCCC         +++++++
     |||              |||             +++++
     |||              |||              |||
     |||              |||              |||
```

The three are written like this:

```text
supports = [{ name = pier part = pier every = 24 long = 3 wide = 3 }]
```

```text
supports = [{ name = pier part = pier every = 24 long = 3 wide = 3 cap = cap }]
```

```text
supports = [{ name = pier part = pier every = 24 long = 3 wide = 3 }]
heads = [
  { support = pier part = pier out = 2 },
  { support = pier part = pier }
]
```

The last one is a flare: each record names its support, and `out` is how far that step reaches past
the column. `along`, `outward` and `inward` set the sides apart, so `along = 0` gives brackets on
two sides, and `edge` and `corner` put stairs or slabs on the rim. Under the deck a step never
reaches past the deck's outermost columns, and it gives way to the columns, caps and footings of
other legs and supports. Of the shipped types only `std_flared` has a shaped top. To give one
to another type, copy the type, name its support and add `heads`.
[docs/types.md](types.md#the-top-of-a-support) has the rules and more shapes.

### Supports in water

With `in_water = yes`, legs, footings and abutments may stand in water, and a support goes down
through it to bear on the bed as it does on land. Its cells take the place of water one for one.

No cell that the bridge sets or clears gains a source by the game's own rule once the plan is
applied. A block that can be waterlogged, such as a wall or a slab that is not double, is written
waterlogged where its cell held a source, a water plant or a waterlogged block, so that the surface
stays whole. It is also written waterlogged where the game would make a source of the cell: two of
its four sides have a source that the faces between let in, and the block below is solid or a
source. A wall that goes down through sand under the water is such a cell. A cell that the bridge
clears is written as water by the same rule, as where a trunk stood in a pool. One such cell can
make the next. Elsewhere a block is written dry, so a cell where the water flowed or fell gets no
source that would pour where no water was. A cleared cell with only one source beside it is left
empty, and water flows into it. A trunk can be the only block holding back a pond above lower
ground. Felling it can let water run through the gap and down the slope. The solve reports the
tree, and the check for a new source misses this flow from an existing one. Move the bridge clear
of the tree, or shore up the bank before solving so that the trunk no longer holds the water back.

A source that the plan makes where there was none must have no way out, or it could pour out of the
water it came from. The solve stops where such a source has, beside it or under it, air, flowing
water or a block that water washes away, such as grass or a torch, with no face between them to hold
the water back. It names both cells. This happens at a thin bank with lower ground behind it, and
where water ends on a flat shelf. Move the bridge or the support there, or, where the source would
be in a block of the bridge, use a kit whose supports are full blocks, which take no water.

Water that falls or flows goes down where it can. Where the plan puts something under it that it
cannot go down into, it spreads as the game lets it: to the sides that are nearest a way down,
looking up to four blocks past the side cell, and to every open side where none is that near. The
plan does not write those cells, so no later plan would take that water away again. A plan that
would turn water this way into a cell that is dry before it is therefore not made. A support first
tries its other places, as it does for anything else in its way. Where none is left, and for a block
that has no other place, such as the deck, the solve stops and names the water, the block under it
and a cell that would get wet. Move the support, or give the water a way. Water that only runs on
into cells that already hold water stops nothing. Nor does water that runs dry once the plan is
built, as where the plan cuts a fall off higher up. A structure that stands in the way of a stream
can make it take another way round, and the solve does not check for that. A cell that a weir or a
lock names as its waterway may get the water, also where a block of a dam is what turns it into the
weir's run through the dam's opening. The same holds for every structure that puts a block there: a
bridge, a wall, a tunnel, a culvert or a weir.

A block of the bridge's own that has been wetted or dried since counts as unchanged, as after a
canal is filled or a river drained. The next solve writes it by the water around it. Where the cell
held water or air before the bridge, it is from then on taken to have held what the block's
waterlogging says, a source where it is waterlogged and else air, and that is what comes back when
the bridge moves away. Only a block that can be waterlogged says this. A full block, such as a
footing, gives back what was there when it was built, also water in a river that has since drained.
The same holds for a wall that replaced seagrass. The record remembers the plant, so drying the
wall leaves that cell's original water in the record. Moving a pier or changing its span can put
sources back in the dry bed. They can run out when a neighboring block changes. Move the bridge
before draining the river, or contain the restored water and drain it again after the move.

Where the bridge already stands, the solver takes what was there from its record. A cell that the
record keeps no state for held no source. The Engine writes every block that holds water after the
rest, so no water flows while a plan is applied. The solver reads the water that is there when it
runs, so a bridge solved before the water it will stand in is placed gets dry blocks.

Without `in_water = yes`, a support that would stand in water stops the solve, and so does an
abutment. A repeated support first tries the other stations in its reach, and one that finds a dry
place there moves to it, which the review says. A support that water keeps out is named for water,
with its box and `in_water`, whatever else is wrong at a station in its reach. Where `in_water =
yes` would only lead to another stop, such as a cap too low over water, the words say that too. A
cap, a step of a shaped top or a leg that ends in the air that would be too low over water while
the legs stand on land says to raise the line. The stops
run from the start of the line. Of the repeated supports that would be left out, only the first is
named. A support that a road or a `keep` box would leave out even with `in_water = yes` is left out
as before.

### Arch, truss and suspension bridges

`std_arch`, `std_truss` and `std_suspension` take the same path through the solver as a type on
piers, and so does a type copied from one of them. Their springings, bearings, towers and anchorages
stand at [fixed places](types.md#supports), and the solver moves one only as far as its
`within` to find bearing. Where the banks reach a support, as under a deck that lies on rock at both
ends, it stays at its place and the ground holds it. A line whose span is longer than the type's `max_span` stops with both
numbers, at the member `max_span` of the type.

A line with bends is built like a straight one and passes the same check, or stops. This was tried
with `std_truss` on lines 16 to 112 blocks long and the other two on lines up to 88, with one
right-angle bend, two bends and a turn back, with bends of radius 3 and more and decks 1 to 9 wide.
What stopped:

* two supports of different parts that would take one block on a bend, such as a tower and an
  anchorage of a short suspension bridge. Two towers, or two springings, are of one part and merge.
  On a tight bend a tower can also stand over the road beyond the bend
* a turn back whose legs are near each other, such as 16 blocks apart under a deck 9 wide, where
  what stands beside the line cannot be laid past the bends
* a copy of a type whose hangers lean, on some bends, where their blocks join nothing

A straight line can stop too. A suspension bridge needs 10 stations, since an anchorage is 10 long,
and an arch 6. On a slant, two supports of one side can take a block together, and where their parts
differ, as a tower's and an anchorage's do, the bridge stops. A longer one avoids it. So can a
bridge that carries a deck which climbs on a slant, where a hanger or a post does not reach what it
is on.

`std_arch` and `std_suspension` are drawn for long spans and are heavy on short ones. Up to about 50
stations each anchorage of a suspension bridge reaches its tower, so no side span shows. The beams
between the ribs of an arch have the height of the rib at the quarters, so the shorter the bridge,
the lower they would cross the road. `std_arch` lays one only where it leaves 4 blocks clear over the
deck ([`clear_over_deck`](types.md#braces)), so a short arch has fewer beams. A level one has
all of them from 38 stations, only the upper ones from 31, and none from 11 to 30.

On a bend a cable can share a column with the edge of the deck, since both round to the same blocks,
and the diagonals of a truss and their joints can stand over the outer columns. The check does not
count those columns. A guide or a support beside the deck that reaches further in within the type's
`clear_over_deck` stops the solve at `roadway_is_clear`, and so does a brace from such things that
does it. A gentler bend, guides further out (`across`) or a lower clear height keeps it off. Higher
than that a brace may pass over the road, as a stay of a fan can. A truss with its chords one block
from the deck stops on many bends, so `std_truss` has them two out, which leaves a slot one block
wide open between each parapet and its truss. The towers of a suspension bridge stand out beside its
girders, so on a bend the inner leg of one reaches well toward the middle of the turn.

When you design a bridge and a tunnel under it in one go, name the tunnel in the bridge's
`crosses`, for example `crosses = [tube]`. This solves the tunnel first. Left unnamed, the tunnel
can move the bridge's piers at the next solve after the build.

Water needs no entry in `crosses`: the bridge finds it under the deck and holds
`clear_over_water` above it. Roadways are read from the elements `crosses` names, and anything built
under the deck that it does not name stops the solve. What lies under natural ground does not, unless
the bridge comes down to it or a support or an abutment stands over it
([docs/types.md](types.md#supports)).

The `formation` asks for ground only where the bridge meets it. At each end it holds every column of
the deck at the block directly under it, keeps the deck and 8 blocks above it clear, and has a face
toward the deck past the end, so that the ground behind an abutment need not slope down under the
span. An [underside](#the-underside-of-a-deck) takes the block under a carried deck, which the
carried element holds in its own formation. In a column of an end that the element holds there, the
end of a bridge with an underside holds the element's height, with the underside from that block
down and the abutment below it, since an earthwork that lists both in `fits` takes one height in a
column. A column of the end that the element does not hold, as at the corner of a slanted end, stays
held under the underside. Beside such a column, an underside 3 or more blocks deep can leave a step
that the slopes of the earthwork can't take, and its solve stops. Under each support it holds the
columns of the legs and footings at the highest rock or soil there and keeps the room above them
clear up to the soffit, under a carried deck too, but for the columns that the carried element holds
in its own formation. It holds in the same way each column where the ground takes the place of a
leg, a footing or a cap, so that a support which the ground holds keeps its ground. It also holds
the rock that took the place of an underside, at the rock's own height, so that an earthwork does
not dig the deck open from below. Where the ground holds a station, by lying under the deck or under
the legs of a support that is left out, it also holds each column of the deck that rests on that
ground, and none of a gap. It asks for nothing else under a span, so an earthwork whose own grade
lies over the ground there still fills it.

Where the ground beside the deck reaches the soffit's height, as on a hillside, a support's column
there is held at the top of that ground, so that the earthwork leaves the hill as it is, and so is
a tower that the ground takes over the deck. Such a column has no row where the top lies above the
box the bridge declares. A column under the deck whose ground stands over the soffit has no row
either, since an earthwork would cut the hill back from it, unless that ground took the place of an
underside and ends under the deck.

The formation also claims every cell that the bridge fills, with the block that was there before,
so that an earthwork that lists the bridge in `fits` can be solved again once the bridge is built.
Such an earthwork is solved after it. Where that block was a log, a leaf or a vine and the bridge
has felled or cut it, the claim is air. It stays the block where the carried element claims a block
of the same tree, so that the earthwork finds the tree whole.

The lowerer lays out nothing. It reads the two saved files and refuses with `missing_solution` or
`stale_solution`. `ae plan` reports for each bridge the supports placed, moved and left out, the
blocks other than air that it takes away and, as `water_replaced`, the cells of water that hold
none after the plan, in `reports/urban_infrastructure.bridge.json`. A waterlogged block keeps its
water, so its cell is not one of them. A plan of a bridge that is already built changes nothing
for it and writes no report file.

One tool, `bridge`, draws the path of a bridge as points at the height of the deck, or picks a road
for it to carry and takes its stations. It gives a new bridge on a path `width = 5`, and none to one
on a road, which has the road's deck.

### Bridges beside each other

Where a ramp leaves a viaduct, two roads lie on two bridges whose decks share an edge. Name one
bridge in the `beside` of the other:

```text
bridge viaduct_bridge {
  carries = viaduct
}

bridge ramp_bridge {
  carries = ramp
  type = std_piers
  beside = [viaduct_bridge]
}
```

The bridge that names the other is solved after it and gives way. It reads the other's blocks from
its solved file, so the answer is the same before and after either structure is built. Its
supports, caps and footings keep clear of those blocks. A support moves within its range, as for
any other obstacle, and the summary says where it stands and which bridge is in the way. Where no
place is free, the solve stops and names that bridge.

An abutment has one place, at the end of the line, so it shares. Where it would set a cell in which
a named bridge has a full solid block, it leaves the cell to that bridge and stands on the block,
and the two stand as one wall. It does so before and after the named bridge is built. When that
bridge moves away or is taken out, the next `solve --stale` solves this one too, and its abutment
fills the cells again. An end block that the type lays as a support, such as a springing of
`std_arch` or an anchorage of `std_suspension`, first goes to another place within its range, like
any support. It shares only where it has none, as with `within = 0`. Where the named bridge holds
less than a full block, such as a slab, a fence or a lamp, or clears the cell or keeps water in it,
the solve stops.

The bridge that is named does not look at the bridges that name it, directly or through others.
Their built blocks do not stop it, and it cannot stand on them. Either bridge may be the older or
the larger one: a viaduct can name two ramp bridges that were built before it. Two bridges cannot
name each other, directly or through a third. Whichever you choose to name the other is the one
that gives way.

The built blocks of a bridge that `beside` does not link to this one, either way round, do not stop
a solve where this one sets nothing. Where it wants a support, the place is not free, and the
message suggests `beside`. That holds for a bridge that is built already, too: after another bridge
was built under it, its next solve can move a pier. Let the new bridge name the older one, and the
older one stays as it is. Two bridges where one crosses the road that the other carries are the
exception: under the deck of either, the other's blocks take a support's place only where the
support would stand in them. That lets a wide footing take the soil right under a leg or an abutment
of the other bridge that bears on soil (`bearing = ground` or `abutment_bearing = ground`), and the
other bridge then stops at its next solve. Let that one bear on rock, or keep the footing clear of
it. A bridge that had moved a support for this reason before moves it back at its next solve. A
block that a person placed stops the solve as before, and so does a block of another element that is
not a bridge, with one exception below. A bridge that found another bridge's built block where it
builds is solved again when another bridge of the assembly is added, changed or taken away.

The road that another bridge carries is built by the road and not by that bridge, so `beside` does
not read it, but the link still counts. Where one of the two bridges names the other there, either
way round, a solve passes over a block of what the other one carries if it stands clear of the
ground: below it, past more blocks of the same element, there is air or a bridge. The deck passes
where this bridge sets nothing, and a support or its cap passes where it takes no cell of the block,
so a footing can lie under such a road. A solve cannot know a road that is not built yet. Where a
support takes cells of it, the next solve moves that support, or stops.

Without the link the solve stops, because a deck over a road more often lacks `crosses`. Name the
other bridge in `beside` if the two stand side by side, or its road in `crosses` if this deck goes
over it. With or without the link, a road under the deck that lies on the ground, or on a built
element that is not a bridge, has to be named in `crosses`. So a ramp that comes down to the ground
under this deck can stop a second solve, and the message says to name it there.

Two unbuilt bridges that do not name each other see nothing of each other, and only `ae plan`
refuses where their parts meet. After you delete or rename a bridge, edit the lists that name it:
nothing edits them for you.

One case goes wrong. Take a named bridge out with `remove = yes`, let the bridge that names it take
over some of its cells, delete the first one from the design and draw a bridge there again. Where
both had the same block in a cell, that block still counts as one of the deleted bridge. The new
bridge then moves a support away from it or stops, and says that the block is not named in
`crosses`. Bringing the old bridge back without deleting it works.

Where two decks touch, the roads decide which bridge holds a cell. Where parts of two bridges
other than supports want the same cell, the plan refuses, unless an abutment leaves that cell to
the named bridge as above.

### Trees, plants and the ground under a bridge

A bridge clears the trees and plants in the cells it sets, those of its ribs, towers, cables and
braces among them, and in the room up to 8 blocks over a deck it builds, by Earthworks' rules. A log there fells its whole tree. The leaves of a tree that
stays, where they reach into the way, are cut with those that would then decay. The room over a
carried deck is the carried element's.

The review says how many trees are felled and names the lowest log of each, up to 8 of them.
Check them before you accept. Logs that touch, by a face, an edge or a corner, count as one tree
where a leaf that grew, one that is not persistent, touches one of them. Logs without such a leaf
count as built and stop the solve, which names a block and its cell: a wall of logs, and a trunk
that somebody left standing, which has to be taken away first. A hut of logs that touches a tree
cannot be told apart from it and goes with it, as with Earthworks.

A felled tree, a plant cleared from the room over the deck and a cut leaf do not come back when the
bridge later moves, and neither does a log or leaf of that tree in a cell where the bridge built. An
earthwork that felled the same tree puts all of it back, those cells with the rest, but a tree
whose leaves the bridge only cut comes back with holes where they were. An earthwork that is
added after the bridge is built did not fell it and brings nothing of it back, not even a bare
trunk. For that the bridge has to be solved again between its plan and the earthwork's first solve.
`ae solve --stale` does it in that order. An earthwork that is solved alone before then still saves
the logs that the bridge built over. A plant that the bridge itself covered does come back, but for
a vine, which counts as part of a tree. Nor does anything come back that could not stand, such as
snow from the crown of a felled tree. Of a plant of two blocks that it covers one half of, it takes
the other too, and leaves water there where the plant stood in water. Snow or another natural block
that the plan would leave on nothing is cleared. Only what the bridge set counts as its own, so a
tree or a plant that has come to stand on it since is cleared like any other.

A log of the bridge's own where a log of the same kind stood, as with piers of logs in a felled
trunk, looks like the tree's. The bridge knows it for its own once the last plan looks built.
Before that, after a move that was never built or a plan that was applied in part, it goes by what
the Engine's receipts say the bridge's plans wrote. A plan writes nothing where the trunk block
stood already, so such a log counts only where the last solve can still tell that the bridge set
that block there, and a plan wrote a block beside it. It can tell where its plan sets the block
there and was applied at least in part, or takes it out of the cell, was not applied in full and
sets such a block somewhere else. A bridge of a kit without such logs never takes one. Any other
log stays where it is, also one of the bridge's own from further back, and so does every such log
without the receipts.

Where such a log is the very block that the trunk had there, an earthwork that puts the tree back
writes nothing in its cell. So while an earthwork lists the bridge in `fits`, the log stays when
the bridge moves away, and the review says how many stay and names the first.

The solver keeps the ground that the bridge covers in
`data/stores/urban_infrastructure/<name>/ground.aeground`, in Earthworks' format, bound to the
solved file. It reads the ground as it was before the bridge, so a built bridge is solved again over
itself, and a support may stand where an old one stood. A cell that a new solve no longer uses gets
its block back in the same plan that builds the new ones.

An earthwork that fits the bridge is built after the bridge is solved, so the next solve of the
built bridge reads ground that the first did not. It may then move, add or drop supports, under
level roads and climbing ones. Where the deck lies level with the ground, the earthwork may also
turn the rock under an abutment into its layer of soil, and that solve takes the abutment one block
deeper. The solve after it changes nothing. Without such an earthwork, and with nothing else changed
in the world, solving a built bridge again changes nothing.

Every cell that the plan clears or gives back names the block that the solve saw there, so a plan
takes nothing else. A block that somebody changed in a cell of the bridge stops the next solve,
which names the block and the cell. Keep the store with the solved file: a solve that finds only one
of the two stops. So does a solve after a change of the assembly's height.

Ground that a solve gives back, under a bridge, a wall, a tunnel or fixtures, is let go once the
world shows that the plan was applied, and a channel dug there or a block put there then stays. A
plan shows as applied where a block that it took away, or put ground over, has given way to that
result, none of those blocks still stands, and one of its new parts stands or none is missing. A new
part is missing where its place is empty or holds what was there before. A plan shows as not applied
where none of its ground or new parts is there, and either one of the blocks that it takes still
stands or a new part is missing. A plan that is built in part, as `ae plan --stage` builds one, can
show both an old block and its ground or a new part, and then counts as neither. Snow and plants
come and go by themselves, so they show nothing either way.

Ground is written back into a cell that has emptied only where water has filled it, so a hole that is
left dry stays, also where the plan was not applied. Where the world shows neither, water brings the
ground back into the next plan only in a cell whose ground water had taken before, and stays in any
other. So the ground stays away where a plan that only took parts away was never built and somebody
broke by hand every part that it took. It can also go the other way, and the next plan then writes
ground into a channel dug where ground was given back; under fixtures each later plan writes it
again. That happens where a plan was built, neither ground nor a new part of it is there any more,
and a new part is missing or a block that it took stands there again. It also happens where only a
part of a plan is built, old blocks still stand, no new part does, and you dig out every cell that
was given back, so build the whole plan before you dig. And a new part that stands is by itself no
result: where water had filled a sunk post's cell before its line moved and no other block shows the
result, as with a single bollard, a channel dug in that cell is written over at every solve. A bridge
or a wall shows no new part, so where you take all of its old blocks down by hand in water before you
build the plan that moves it, it can read as built and leave the water where ground was owed: build
the plan instead. And where you let water into owed ground on both sides of a cell that the plan
clears, the solve can stop on `water_unchanged`, though the plan would leave no water there: put
ground back into the flooded cells and solve again.

Ground that a solve has written into water counts from then on as what the cell is to hold. If the
water then drains or freezes, or you put another block there, before the plan is built, the next
solve stops and names the block and the cell. Put there the block that it names as expected, or
water, and it solves. It counts too where the line moves back over the cell before any plan is built
and sets a block of its own there: the first solve goes through, and the one after it stops on the
water. Put there the block that it names, and it solves.

A rollback gives back blocks and not files. After you roll a plan back, put these back as they
were before the solve that the plan built, or the next solve takes the bridge to stand where it no
longer does:

1. `data/solved/<name>.solved`
2. `data/solved/<name>.formation`
3. `data/stores/urban_infrastructure/<name>/ground.aeground`

The same holds for each other element that was solved for the plan, as
[Earthworks](https://github.com/AssemblyEngineers/assembly-earthworks/blob/main/docs/reference.md#move-or-remove-a-built-structure)
says of its own. Keeping `data/` in version control is the simplest way to do it.

A plan is only made of the elements in the design, so deleting a built bridge leaves its blocks.
[Take it out](#taking-a-structure-out) first, which gives back the ground where it stood.

## Walls

A `wall` follows a line and holds something back or keeps something out. It takes [the members of a
structure](#the-members-of-a-structure) and these.

| Member | Type | Meaning |
| --- | --- | --- |
| `returns` | Integer | How far the wall turns back at an end where the ground behind falls away, 0 to 64, 0 for never. The type says when left out |
| `top` | Word | `crest`, for a top that follows the ground, or `line`. The type says when left out |
| `top_up` | Integer | How far the top is above the ground with `top = crest`, 0 to 384, refused where the top is set from the line. The type says when left out |
| `top_height` | Integer | How far the top is above the line, 1 to 384. It wins over `top` and `top_up` |
| `faces` | Word | `none`, for a wall that stands free, or `back`, for one that holds the ground behind it. The type says when left out |
| `holds` | Word | `nothing` or `water`. With `water` the wall [holds water](#walls-that-hold-water). The type says when left out |
| `water_level` | Integer | The height of the highest water block a wall that holds water holds. Left out, it is the block under its coping |
| `max_step` | Integer | The most blocks the top may step from one station to the next, 1 to 384, 1 by default |
| `formation` | Data file | What the solver saved for earthworks, in Earthworks' format. The solver writes it |

`type` is any wall type, `std_retaining` by default. `std_retaining` holds a steep cut or the edge of
a terrace, `std_headwall` closes the ground around the end of a passage, `std_barrier` stands free,
and `std_quay` and `std_dam` [hold water](#walls-that-hold-water). A bridge or tunnel type stops a
wall. `section` is not read. `kit` left out is the shipped plain stone.

The line of a wall is the front of its top. The front is on the right, looking along the line, the
thickness goes to the left, and the ground a wall holds is behind it, on the left. To turn a wall
round, write its path the other way. [Wall types](types.md#wall-types) gives the shape.

The wall is unbroken from its top down to bearing along its whole length. Where the ground drops, it
goes down to meet it, and where bearing is close under the top it goes into the ground for the
type's `least_courses`. No course hangs. At an end behind which the ground stands below the top, it
turns back by `returns` to close the hollow. Where the ground still stands below the top past the
return, a wall with a face says in its summary that a hollow stays open there. Where the ground
stands over the whole top, as it can with `top = line` or `top_height`, the summary says at which
stations the wall is under the ground. A wall places no fill: an [earthwork](#earthworks-over-parts)
does that.

With `top = crest` the top follows the highest natural ground beside the wall at each station, and
with `top_height` it is that far above the line. It steps in whole blocks, and a step of more than
`max_step` from one station to the next stops the solve. A top that is set from a line that climbs
takes the [steps of a climbing line](#steps-of-a-climbing-line), so that beside a bend or on a slant
two columns side by side are within `max_step` too. Where no heights keep that, the solve stops.

A wall that carries an element ends directly under its deck, with the coping between, so it takes no
`top`, `top_up` or `top_height`. Where the road climbs, each column of the wall ends under the deck
that lies over it, which beside a bend can be that of a station the column is not square to. The
wall sets no cell of the deck or over it, and claims the deck along its stretch as
[a carried kind declares](#what-a-carried-kind-declares).

The wall's columns may stand in water, as a support's do, under the shared rules on water. The wall
stops when its own blocks take the place of the whole bank between water and an open cell beyond,
since it's then all that holds the water, and an ordinary wall isn't built to be tight. That is
judged square to the wall, and to each return by its own line, through the blocks of that piece
alone, and down through those where there was open space before. The stop names the water and the
cell. A wall that [holds water](#walls-that-hold-water) is held to other rules. Where some natural
bank is left between, the wall solves. Water is not followed along a wall or a return, so what only
the end of a return holds back stops nothing. A wall's plan says in
`reports/urban_infrastructure.wall.json` how many blocks it takes away, as `blocks_removed`, and how
many cells of water, as `water_replaced`.

The formation asks an earthwork that lists the wall in `fits` for a face along the back of a wall
with `faces = back`, so that the ground slopes away from it. A wall with `faces = none` asks nothing
of the ground behind it. The formation also holds the columns that the wall and its supports stand
in at the ground that is there, and those beside the top where it follows the ground, so that the
earthwork neither digs under the wall nor buries it deeper. Where the wall asks for a face, the
slopes of the earthwork meet those columns, except near ground that the wall asks to have raised or
lowered: there a column is held by itself, and the earthwork may end in a step against it. A wall
with `faces = none` holds no ground, so each of those columns is held by itself: the earthwork leads
no slope away from it, moves no ground on its account, and where it cuts or fills beside the wall
for something else, it may end in a step against it. The wall's own cells are claimed, so an
earthwork solved by itself once the wall is built gives the same answer. After the wall is solved
again, as `ae solve --stale` does, the answer holds another digest of it and the plan stays empty.

A wall can stand right beside a road, with its footing under the edge of the deck. An earthwork that
fits both gives the ground there the height the road asks for. Leave one column free between the
front of the wall and the deck: a batter that starts at the deck has blocks in its way, and the
solve stops. Where the road lies deeper or higher than the ground, build it with its earthwork first
and add the wall after that. In one plan the footing stands level with the ground the road asks for,
and the earthwork stops.

A wall declares a box: the columns of its stretch, widened by how far its thickness, batter,
footing, coping, returns and added shape reach, from the bottom of the world to the top of the
assembly.

One tool, `wall`, draws the path of a wall along the front of its top, or picks a road for it to
carry and takes its stations, as [the bridge's tool](#bridges) does. It writes nothing beside them,
so a new wall is a `std_retaining` with the plain stone kit. What the height of a point means is for
the wall to say. A wall with `top = crest`, as a new one has, follows the ground, and the points do
not set its top. With `top = line` a point is the highest block of the wall there, under its coping,
and `top_height` counts from the points. The path is held to `max_grade`, 1 in 6 where the wall
writes none, only where the top takes its heights from the points: with `top = line`, `top_height`
or `carries`.

### Walls that hold water

With `holds = water`, which the type or the wall can say, a wall is built to have water against it,
as a quay or a dam is. It holds water up to `water_level`, or up to the block under its coping at its
lowest station when that is left out, and the highest block without a coping. A `water_level` above
that stops the solve, which gives the most it can be.

What holds the water is every cell of the columns under the top, from the lowest block of each up to
that level:

* Each is a full block that neither falls nor is waterlogged. A kit that draws a slab, stairs, a wall
  block, bars or gravel there stops the solve, which names the part and the block, and so does a
  block from outside the game that has a `waterlogged` property. A batter, a footing past the foot,
  a return and a coping are not part of it, and one of those blocks that can be waterlogged is written
  waterlogged where it stands in water.
* What is under it, down to the lowest block that the wall sets in a column beside it, is a full
  block, or sand or gravel that rests on something. The wall goes at least one block into the ground.
* Past each end, water cannot get behind the wall at or under the level. This is judged in the
  columns that the wall would take if its line went on four blocks: water that comes into them from
  the front is followed level and down, and must not reach the back. Natural ground stops it, and so
  does a full block that stands there, such as a wall that is built. What the wall itself sets past
  its end, such as a return, does not count, so a wall cannot tie its own end. A post or a short
  wall against the end does not tie it either, since water goes round it. Nor does a wall built
  across the end, however long, where it is less than four blocks thick and there is open space
  beyond it, since what is beyond is within those four blocks. A wall that is only
  planned is not seen, so build it first. A block that an element wrote which follows the wall, such
  as the water or the ground of an earthwork that lists it in `fits`, opens no end: that element is
  solved after the wall and answers for its own water. A cell that it dug to air has no such record,
  so it opens an end like any other, and so do its blocks once it has left the design. An open end
  stops the solve, which names the end, the first open cell and how many are open, and the highest
  `water_level` that would tie both ends where there is one.

Nothing further than those four blocks is looked at. Something longer that stands against an end
and stops short of the bank can hide a way round, and so can water that comes from further along, so
run the line into ground that rises above the level.

The finished columns are what the check rows `sealed_face` and `ends_tied` read. The formation
declares them as sealing, so a water body of an earthwork that lists the wall in `fits` takes them
as its bank. With `top = crest`, a wall that holds water and faces back measures its top from the
ground behind it alone, since a lake may be dug in front, and its formation holds neither the column
in front of its top nor a step of its batter that the ground buries.

```
water_body pond {
  shape = lake
  points = [[5, 0, 17], [31, 0, 17], [31, 0, 28], [5, 0, 28]]
  level = 0
  depth = 3
}
earthwork grade {
  areas = [{ box = { min = [2, -8, 8] max = [40, 8, 36] } }]
  cut_slope = 1
  fill_slope = 1
  fits = [quay, pond]
}
```

This is a lake in front of a `std_quay` along z 16 from x 8 to 28. A column of a quay that has
ground up to the water level gets no water, so the lake's outline may run over it. Over the back row of
a dam, Earthworks stops instead, since it would put water in a cell that the dam seals, so end the
outline at a dam's face. `std_quay` has nothing past its face, so a lake may end short of the quay's
ends or run past them. Where it runs past them, lowering it leaves air there that opens the ends,
so write the new `water_level` on the quay as well. To raise it again, raise the lake and apply, and
only then take `water_level` out, since one solve that does both stops. When a quay moves or grows into a lake that is there already, draw the lake's
edge in front of its face: Earthworks stops an outline that runs over the new columns, which stand on
the lake's bed. Keep a lake at or under the level that its wall holds. Nothing checks that, and
Earthworks takes the columns above the level as bank too.

A type that you write can give a wall that holds water a footing past its face. Where such a wall
faces back, the formation holds that ground at the top of the footing, so a lake reaches over it to
the face. This has a cost. An earthwork that lists the wall cuts that ground down to the footing,
lake or no lake. A lake in front of it has to run past both ends of the wall, because a column over
the footing that the lake does not cover has nothing at the water level, and Earthworks stops there.
A wall with `faces = none` holds its footing at the ground, and with `top = crest` the columns
beside its top too, so water reaches its face only where it stands higher than that ground, as
behind a dam. A dam has a solid crest.

A [weir](#a-dams-spillway) that names the wall in `dam` takes an opening out of it for a spillway.
The wall then keeps its footing below the pool that the spillway falls into.

The review gives the level the wall holds, and how many cells held flowing water where it stands.
Deleting a wall that holds water from the design leaves its blocks standing, so they go on holding
the water. [Taking it out](#taking-a-structure-out) removes them. When you move such a wall, move
the edge of its lake with it.

## Locks

The kind `lock` builds a chamber with a gate at each end that steps a canal down from one flat water
to a lower one. Its gates do not move. Working gates are for another extension to add.

```
lock step {
  path = [[24, 0, 16], [34, 0, 16]]
  upper = head_water
  lower = tail_water
}
earthwork grade {
  areas = [{ box = { min = [0, -20, 0] max = [63, 12, 31] } }]
  cut_slope = 1
  fill_slope = 1
  fits = [step, head_water, tail_water]
}
```

Here `head_water` and `tail_water` are water bodies that end a block before each point. One stale
run solves the lock and then the earthwork, before anything is built.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `path` | Two positions | Required | A point at the upper water and one at the lower, the gates standing on them |
| `upper`, `lower` | A `water_body` | The world's water | The water at each end |
| `clear_width` | Integer, 1 to 64 | The type's, 5 | The blocks of water between the walls |
| `chamber` | `lower`, `upper` | `lower` | The level the chamber holds |
| `gates` | `solid`, `none` | `solid` | Whether the lock has gates of its own |
| `type` | A `lock_type` | `std_lock` | [Its sizes](types.md#lock-types) |
| `kit`, `section` | As other structures | `plain_stone`, `lock` | Its blocks |

The path is straight, along an axis or on a slant, where the chamber steps to one side as it goes and
the gates stay square to the longer direction. A path with a bend stops. It may be drawn from either
end, since the upper end is the one with the higher water. The height of a point only picks the water
where one lies above another. Each point is on land beside its water. For a point that lies in a named
water body the solve stops and says where the land begins.

With `upper` or `lower` the level, bed and width of that water are read from the design, so the lock
solves before the body is dug. The body has to reach the column just past the point, on the side away
from the chamber. Without them the water in the world there counts. No water at an end, or the same
level at both, stops the solve.

The walls stand from below the lower bed, down to bearing as a wall's footing does, to the type's
`margin` over the upper level. The clear width need not be the canal's: head walls run out from each
gate as far as it takes to tie the water of that side into the ground, and a sill under each gate
goes up to the bed of its side. The chamber's floor is at the lower bed, and the lock writes its
water, all sources.

A head wall ties into ground that stands as high as the water beside it, or stops the solve. A water
that stands higher than the land around the lock needs its banks built first. The ground under the
chamber floor has to be solid too: over a cave there, the earthwork that fits the lock stops, saying
that it would fill part of an existing cave. Move the lock off it.

The lock takes the grass, flowers, snow and other plants where it stands, and they come back when it
moves off them.

After water has run, an open lock moved downstream between two channels that are water bodies dug by
Earthworks takes a second solve and plan, and is dry until then: the first plan puts ground back in
the upper channel, and the second opens it.

Deleting a lock from the design leaves its blocks in the world, and an earthwork over them then stops
at them as at anything built. [Take a built lock out](#taking-a-structure-out) before you delete it.
That works for an open lock that water runs through too.

The walls, sills and gates seal in the formation, so an earthwork that lists the lock and both bodies
in `fits` takes them as the banks between the two waters. The check reads `chamber_closed`,
`upper_gate_seals`, `lower_gate_seals`, `waters_apart`, `water_as_stated` and `water_unchanged`. The
last one stops a lock whose cut would take or let in water that is neither of the two, such as a pond
over the chamber.

### Gate slots

The lock has two [slots](#slots), `upper_gate` and `lower_gate`, with a place in each column of the
opening, over the sill, facing along the path. A part of another kind that fills the opening from its
place takes the cells that the lock's gate or water has there, since its role is of a higher class.

Declare the part in the lock's design file, below the lock. From another file the plan stops with
AE3004 at the lock and at the part, and leaves both out: in either gate of a solid lock, and in an
open one where the part meets the water that the lock writes. Where such a part is added after a
solid lock is built, `ae solve --stale` is refused with the same finding. Above the lock in its file
the plan does not stop, yet the part gets none of the cells that the lock writes: the gates of a
solid lock and the water of an open one. At most AE5007 notes that the part wrote nothing. In each of
these cases, move the part into the lock's file, below the lock.

With `gates = none` the lock leaves its own gates out, so that an extension, for a mod such as
Create, can bind working ones to the slots. With nothing bound, both openings are open: the upper
water runs into the chamber and out into the lower water. With `chamber = upper` the chamber's water
then has nothing to hold it, and runs out of the lower end once the lock is built. The lock still
solves, and its summary and the plan report say so and name the empty slots. The two gate rows are
skipped. The earthwork takes the openings as spills. The openings and the chamber, up to the upper
water, are the lock's [open waterway](#open-waterways).

Where an opening goes below the surface of the lower water, the lock writes water there, since the
game would make sources of those cells, and a rollback would leave them behind. The cells above are
left empty. Water that flows into a cell of the lock that holds no block once it is built stops no
later solve.

Whether a bound part closes a gate is not the lock's to judge, and the lock cannot tell which of its
two gates a part stands in. It warns only where nothing at all is bound to it. With anything bound,
its summary names what is bound and says that a slot no part fills is open, so look at both gates,
and that a part which fills one has to be in the lock's file, below the lock. A solid lock does not
become stale when a part is added. An open one does, since its warning asks what is bound.

Once a bound part's blocks have been applied to the world, the lock solves over them, in its gates
and in its chamber. It knows them from the receipts of the plans that `ae` applied to the world, so it
needs those receipts and the part still in the design. Any other block that is placed or broken in a
gate opening or in the chamber stops the next solve, even one of the same kind as the part's. That
holds up to the walls' top, or up to the ground that the lock took there if that was higher. In a
gate column the stop names the block and says what belongs there, and in the chamber it says that the
block has changed, and where.

Higher than that over a gate or the chamber, natural ground such as stone or dirt is taken without a
word, as a hill over the lock is, and other blocks stay. What is put on top of a wall stays too,
except in a cell where the lock took a plant. There a new plant is cleared again, and any other block
stops the next solve.

Taking a part out of the design leaves its blocks standing, and the lock then stops at them. Put the
lock's own blocks back where the part stood: its gate blocks in a solid lock, and in an open one
water up to the surface of the lower water and nothing above it. Or roll back the plan that placed
the part with `ae rollback`. That takes back all else that the plan built too, and the next plan
builds what is still in the design again. Either way the lock then solves.

## Culverts

The kind `culvert` builds a short lined passage that lets water through an embankment. It has a
barrel with a roof, walls and a floor, and a headwall at each end.

```
culvert pipe {
  path = [[31, 0, 14], [31, 0, 34]]
  crosses = [street]
}
earthwork grade {
  areas = [{ box = { min = [0, -16, 0] max = [63, 31, 47] } }]
  cut_slope = 3
  fill_slope = 3
  shoreline = change
  replant = none
  fits = [street, pipe]
}
```

Here `street` is a road that crosses a channel 3 wide, whose bed lies 3 below the ground around it.
One `ae solve --stale` solves the road, the culvert and the earthwork before anything is built.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `path` | Two positions or more | Required | A line along the water, which may bend. The headwalls stand at its two ends |
| `channel` | A `water_body` | The world's water | The water the culvert serves, a body with `shape = channel` |
| `crosses` | Roads | None | The roads over it, whose decks the barrel stays under |
| `headwall` | A `wall_type` | `std_headwall` | The walls at the two ends |
| `clear_width` | Integer, 1 to 64 | The type's, 3 | The fewest blocks between the barrel's walls |
| `clear_height` | Integer, 2 to 32 | The type's, 3 | The fewest blocks from the floor to the roof |
| `type` | A `culvert_type` | `std_culvert` | [Its sizes](types.md#culvert-types) |
| `kit`, `section` | As other structures | `plain_stone`, `culvert` | Its blocks, of the roles `wall` and `invert` |

The path runs along the water. Without `channel`, its X and Z place the barrel. With `channel`, the
body's own line places the barrel, so that the barrel's columns are the channel's on a slant and round
a bend too, and the path says only where the culvert begins and ends. Such a path stays in the
channel's water and runs along it: it may not run across the channel or turn back. The floor comes
from the channel: it replaces the top of the bed, so that the first clear block is the lowest block of
water. The height of a point only picks the water where one lies above another. The summary says at
which Y the floor lies. Both ends of the path have to be in water.

The barrel takes the channel's size. It is at least as wide as the channel and at least as high as
the water is deep, with one block of air over it, and never less than the type asks. A `clear_width`
or `clear_height` written on the culvert that is too small for the water stops the solve with both
numbers. Under a bed that falls, the floor steps down with it, a block at a time. A step of more
than one block stops the solve, as does a bed that rises along the flow, since water would stand
behind it. Under a slanted or bent path a sill one or two blocks long is dug out and not refused,
because the rasterized line passes over the bed in the same way.

A road in `crosses` needs 2 blocks of ground between the barrel's roof and the ground under its deck.
A road that is too low stops the solve, which says how much is missing. The culvert carries nothing:
the earthwork carries the road over it, and lists the culvert in `fits` with the road.

Where the culvert serves water that is already in the world, leave `channel` out, and give the
earthwork `shoreline = change` and slopes that reach down to the water, as above. The water that is
there stays, and the game lets it run into the barrel once the embankment is open. The plan writes
water only in cells that the barrel takes in below the water and that held something else, such as
ground or a water plant, as on a slant or under a step of the bed, and taking the culvert out gives
back what stood there. Don't declare a
`water_body` over water that is already there. The earthwork then stops, since it would change that
water. Where the culvert cuts through a long embankment that already stands across the channel, the
game may leave the middle of the barrel dry, since water does not run on forever. After water has run
into a barrel cut through a standing dam, the next plan lists those cells as `water>air`, and applying
it changes nothing for long, since the water runs back.

Name a `water_body` in `channel` where the same plan, or an earlier one, digs it. The culvert then
reads the channel's width, level, depth and line from the design, and the earthwork lists the culvert,
the road and the body in `fits`.

The check reads `clear_space_open`, `invert_level`, `water_runs`, `water_off_fill` and
`water_unchanged`. Ground that another structure of the design puts in the barrel is named by the
solve. To remove a built culvert, [take it out](#taking-a-structure-out) before deleting it, which
gives back the ground and the water it displaced.
Plants that somebody set in a channel which an earthwork dug don't come back with it: there the
earthwork's own water does.

## Tunnels

A `tunnel` is a lined passage under a line. It is bored through rock with the ground above left
alone, or built as a [covered box](#covered-tunnels) with the ground put back over it. It takes
[the members of a structure](#the-members-of-a-structure) and these.

| Member | Type | Meaning |
| --- | --- | --- |
| `clear_width` | Integer | The width of the clear space, 1 to 65, in place of the type's. Without either, it is the width of the carried deck, so a tunnel with a path of its own needs one |
| `min_cover` | Integer | The least solid blocks over the lining, 2 to 384, in place of the type's |
| `crosses` | Elements | Elements with the [members of a host](#members-of-a-host) that the tunnel passes under |
| `guard` | `bore` or `none` | Asks for a [protection around the bore](#the-protection-around-a-bore), or for it to be removed. Left out, the solve does neither |
| `formation` | Data file | What the solver saved for earthworks, in Earthworks' format. The solver writes it |

```text
tunnel adit {
  path = [[24, 0, 16], [196, 0, 16]]
  clear_width = 9
  section = bore
}
```

`type` is a tunnel type, `std_bored` by default. Its `method` says how the tunnel is built:
`bored`, `covered` or `either`. Each open end gets the type's [portal](#tunnel-portals).

The clear space starts one block over the line, so a path gives the floor that traffic stands on, and
a tunnel that carries a road takes the road's heights. The lining goes round it in the layers of
`lining`, or as the kit section that `section` names draws it. Ribs and lights are the records of the
type's `rib` and `sections`. A portal takes its stations out of both rows. Ribs are spaced evenly
over the stations left to them. Each station of a rib gives a line one block thick across the floor
and the roof, joined up the walls. A carried road's deck stays the road's, and the
lining is built round it. The clear space stands over every block of that deck, also where a slanted
or curved end of the road steps past the width, so no lining stands on the road inside the tunnel.

The road may hold blocks above its deck in the bore, such as raised walks, bottom slabs on a climb,
railings or signs. The tunnel reads the road's formation and leaves those blocks to the road. It
keeps the roof at the type's height and needs at least two clear blocks above the highest block
of the road in each column. A claim that only clears a cell, keeps it open or marks a spill leaves
that cell in the bore. The tunnel treats every other held cell as a road block, including in an
older formation. If the road only clears those cells, solve it again with a version of its extension
that marks cleared cells.

Past each end the road is the road's own: over its deck there, as high as the clear space, the tunnel
lays no lining, rib or light, so a road that turns or curves at an end gets out. The mouth looks the
way the road goes on.

The tunnel takes blocks only where its lining and its clear space are. Whatever stands above the
lining is left alone. Where it does build, it takes natural ground, as Earthworks tells it, and also
what the game makes and hardly anybody builds with: ice and packed ice, snow blocks, moss,
dripstone, amethyst and its buds, calcite, smooth basalt, sculk, raw ore blocks, infested blocks,
cobwebs, magma and mushroom blocks. Only the tunnel takes these as ground, and a support does not
bear on them. What it takes comes back when the tunnel moves, with these exceptions: a tree that
reaches into the bore is felled whole, and a vine that hangs through it is cleared along its whole
length.

The review gives the length, the least cover and where it is, and the cover by station, with stations
counted from the start of the tunnel. Cover is the first run of at least `min_cover` solid blocks on
each other over the lining, natural or built, or the longest run where none is that long. Air, logs,
leaves, plants and what grows in a dry cave, such as vines, pointed dripstone and cobwebs, are
passed over, and the count starts anew above them. Water, lava, any other block that does not fill
its cell, such as a torch or a rail, and the top of the assembly end the count. The surface of a
road in `crosses` counts whether it is built yet or not, and is the last block that does. A covered
station is given the cover it has once its earthwork has run: the solid blocks that lie on each
other from the roof up. Nothing is passed over there, since the ground over a gap would hang over
the open cut.

A solve stops for these, and names the block or the stations:

* a station with less cover than `min_cover`, water or an open pit over a thin roof of a bore among
  them, but for the [approach](#tunnel-portals) at a bored end. The stop names what cut the count
  short. A covered station stops only where no earthwork can make the cover up: where natural ground
  lies over a gap above its roof, or where a road in `crosses` passes too close over it
* a block that somebody built where the lining or the clear space would be. Where such a block is
  ground in this assembly, list it in `extra_natural` of `settings earthworks`, which also makes it
  bear for supports across the assembly
* a road in `crosses` at the tunnel's own level or under it. `crosses` lets a tunnel pass under an
  element, not through it
* a log that [no grown leaf touches](#trees-plants-and-the-ground-under-a-bridge) in the way
* a cave or other void longer than the type's [`max_void`](types.md#tunnel-types) stations, 32
  by default. A shorter one is lined straight through as a tube that stands by itself, and nothing
  around it is filled. A covered station does not count, since its box stands by itself. The review
  names the covered stations that have nothing under them. A line that no longer reaches the cover,
  as after a move, can stop this way too, and a larger `max_void` does not help it: lower the line or
  move it into the hill
* water or lava that would run into the finished tunnel, such as at a mouth. Water that the bore
  passes through is lined out, and a liquid that only stands against the lining stays. Lava in the way
  of the lining or the clear space stops the solve, since a structure may not replace it
* a falling block that would be left with nothing under it. One that rests on the lining stays
* a line that passes over itself with no block between the two clear spaces. Passes at one level
  join into one wider room
* a covered column that needs ground above the top of the assembly

The solver records what it cuts in
`data/stores/urban_infrastructure/<name>/ground.aeground`, as for a
[bridge](#trees-plants-and-the-ground-under-a-bridge), with the same files to put back after a
rollback. Deleting a tunnel leaves its blocks. [Take it out](#taking-a-structure-out) first, which
gives back the ground.

The tunnel keeps the cells of its clear space. A part that a [fixtures](#fixtures) element places
inside the bore belongs there when the element names the tunnel in `carries`: one more solve of the
tunnel settles it, and the parts move with it. A part of an element that does not name the tunnel is a
change to those cells. The tunnel is stale as soon as the part is built, and the parts have to be
rolled back before anything in the assembly can be planned again.

An earthwork that fits a tunnel is not told to keep the ground over it. A pad or a cut that goes over
the tunnel can leave less than `min_cover`, and the tunnel's next solve then stops at that station.

### The protection around a bore

A `protection` is a box that keeps out of the plan every element that it does not list in
`allows`. One around a tunnel keeps other work out of the bore, whether or not the tunnel is built
yet. A tunnel asks for one with `guard = bore`.

```text
tunnel adit {
  path = [[24, 0, 16], [196, 0, 16]]
  clear_width = 9
  section = bore
  guard = bore
}
```

The tunnel's solve then offers a `protection` with the solved file, and accepting the solve writes
it. Its name is the tunnel's with `_guard` at the end.

```text
protection adit_guard {
  box = { min = [24, -1, 11] max = [196, 9, 21] }
  allows = [adit]
}
```

The box goes around the clear space, the lining and the ribs from portal to portal and is cut to the
assembly's bounds. It has no margin, so nothing is kept free outside the lining. Portals and
approaches are no part of what it is drawn around, though the box of a slanted or curved line can
take some of them in.

The solve lists the tunnel, the elements that it names or that name it (`carries`, `crosses`, an
earthwork's `fits`, fixtures and whatever stands `on` it) and every element with a built block in the
box, so accepting a tunnel does not stop what stands there. Any other element that has to build in
the box goes into `allows` by hand. That goes for an element that only starts there and runs on
outside, which the box of a slanted or curved line can take in past the mouth or beside the bore.
The stop gives the corners of the box and not the name of the protection, so look for the protection
with that `box`. A [fixtures](#fixtures) element that is not listed does not stop. It leaves out the
places in the box and reports them as `protected`, and listing it brings them back. New lamps of the
tunnel itself come with `ae solve --stale`, which solves the tunnel too. Solved by themselves they
place nothing until the tunnel has listed them.

The next solve of the tunnel finds the block by its name. It sets `box` again, keeps every name that
`allows` has and adds the new ones, so a moved line moves the protection and never adds a second one.
A box that was changed by hand is set back then. The solve is refused when the name belongs to
something else, which taking `guard` out of the tunnel gets past, and when the new box would overlap
a protection that has no `allows`.

Two protections that both have `allows` may overlap, as those of two slanted tunnels close beside
each other do. Before either is accepted, such tunnels stop each other and `ae solve --stale` offers
nothing. Solve one by name and accept it, add the other to its `allows`, and run `ae solve --stale`.
Accept the second protection that it offers. Where the first tunnel then stops at that one, add the
first to its `allows` too and solve again.

`guard = none` offers to remove `adit_guard`. `ae solve --stale` can end at an element that the
protection stops before it comes to the tunnel, so then solve the tunnel by its name:
`ae solve adit --assembly bay --component urban_infrastructure --solver tunnel`. The offer is
refused when the protection's `allows` no longer names the tunnel. Delete the block by hand then.
Leaving `guard` out of the tunnel removes nothing: the protection stays as it is, and no solve
brings it up to date.

A tunnel with `guard` that is [taken out](#taking-a-structure-out) with `remove = yes` offers to
remove its protection with that solve. Deleting the element alone does not: the protection is a part
of the design, so it stays when the tunnel or another element that it lists is deleted, and a plan
then stops with `AE2490`. Delete the protection too, or take the name out of
`allows`, and take `allows` itself out when no name is left. A solve only adds names, so it does not
do that. Where a tunnel is renamed, rename its protection to match, or the next solve sets a second
one beside it.

A new or changed box leaves stale every other solve in the assembly that does not stand in its
`allows` and asks for the protections, as structures, fixtures and earthworks do. Solve them again.
Those whose work is outside the box come out as before.

One straight box around a long slanted or curved line is large and takes in much ground that has
nothing to do with the tunnel. Work there stops until it is listed, a block placed by hand anywhere
in the box makes the built tunnel stale, and the solve records every block of the box in both of its
solved files. For a level tunnel running 200 blocks along each axis, the two files were 22.5 MB with
`guard = bore` and 2.5 MB without. For a straight one 200 blocks along one axis they were 2.1 MB and
1.5 MB. Leave `guard` out where the box would be large.

### Tunnel portals

Each open end of a tunnel gets a headwall, a collar or the drawn `portal_section` of its type, or
nothing for `flush`. [Types](types.md#portals) says where a portal stands and what it is made
of. The review names the station of the line at each portal and how many stations are left to the
approach. A bored line may run well past the hill at both ends: what it leaves out there is the cut.
A headwall or a collar reaches `portal_out` further to each side than the lining, so a line near the
edge of the assembly needs that room. The front row of the floor across the opening is a sill of the
same block as the headwall or collar. A road keeps its own floor.

Where the line leaves a mouth at a slant to x and z, a headwall or collar takes one of two shapes.
The slant is measured against the nearer of the two axes: at 1 in 8, the line moves one block aside
for every eight along.

* Up to and including 3 in 8, a square face. It is flat along x or z, so the opening, the frame, the
  lintel and the sill run straight, and the lining is carried forward to it.
* Steeper than that, a frame of even width. It follows the slant of the line, is equally wide on both
  sides of the line when measured along its face, and the jambs beside the opening and the lintel
  over it are of the `portal` block.

Each mouth is decided by itself. A square face needs more room than a frame. Where it would reach
into a bridge or tunnel that goes on from that end, into a structure that the tunnel crosses, into a
keep box or a protected box, into a block that somebody built or another element's block, which the
tunnel may not replace, or past the edge of the assembly, the mouth gets the frame of even width. So
does one whose face would open beside water or lava. The room is judged down to where a headwall is
founded, and straight out of the opening as far as the way in goes, except for built blocks: the
next element of a joint builds there. Where the frame has no room either, the mouth keeps the front
that follows the stations, which fills the gaps between neighboring columns of the sweep so that the
wings meet the lining on both sides. A mouth gets neither shape where another tunnel carries the same
road on within the clear width and one station past it.

The summary says which shape each mouth on a slant got, with the reason where it is not the one that
the slant asks for:

```text
The near mouth is on a slant and gets a frame of even width, since a square face would reach into a protected box. The far mouth is on a slant and gets a square face.
```

A frame of even width needs the line to be straight from the portal over the clear width and two
stations into the tunnel. A square face also takes a line that bends there, as long as no station of
that stretch is more than 3 blocks off the line along which it leaves the mouth. Where the line bends
more than a shape allows, or a mouth on such a bend has no room for a square face, the front follows
the stations, and the summary says that the line bends there. The columns that a shape adds are part of the portal and need no cover. A slot
of the type, such as one for lamps, has no places at the stations that a front stands in. A drawn
`portal_section` and a `flush` end have neither shape.

Here a tunnel goes through a ridge 16 blocks high that rises a block for every three, with one
earthwork over the whole of it:

```text
tunnel tube {
  path = [[4, -56, 48], [123, -56, 48]]
  clear_width = 5
}

earthwork hill {
  areas = [{ box = { min = [0, -62, 0] max = [127, -12, 95] } }]
  fits = [tube]
}
```

Use one Area over the whole hill. The ground along the edge of an Area keeps its height, so where two
Areas meet inside a hill, the rows beside the boundary often cannot be met and the earthwork stops.

The default slopes of 1/3 ask two things of the place:

* The hill rises no more steeply than that. On a steeper one the earthwork stops with "The terrain
  exceeds the Fill slope", and `cut_slope` and `fill_slope` have to be at least as steep as the hill.
* The Area is wide enough for the cutting to climb back to the ground, which takes three columns for
  each block of depth. The line above has 48 columns on each side. With 24 the earthwork stops with
  "The slopes cannot meet here".

The tunnel's `formation` asks an earthwork that lists it in `fits` for:

* The ground over each portal and behind it as it is, as wide as the portal, so that nothing there is
  cut. On a slant, that takes in the columns between the front of the portal and the lining.
* The floor level over the approach, and two stations past a portal where no station was left out. It
  is the line for a path of its own and a block under the deck for a carried road. At a mouth with a
  square face or a frame of even width, that takes in the columns straight out of the front too, as
  far as they are within the portal's width. A bored tunnel asks for them also where the lining of a
  station further in reaches, and over the first six blocks out for the whole width of the face. A
  covered tunnel leaves out those that a station from the portal inward reaches. The earthwork cuts
  down to it, or fills up to it where the ground lies lower, so a line that runs out over a valley
  gets an embankment. The faces are on the sides of the tunnel and of the held ground, and the
  earthwork's slopes widen the cutting or the embankment from there.
* At a covered end, the earthwork fills behind the portal. The floor level before it keeps that fill
  out of the mouth.

The approach just past each mouth is the earthwork's to empty. Where the tunnel asks it for the floor
level, or for nothing, the tunnel takes no block there, so a torch, a fence, a tree or sand standing
there stays, and without an earthwork the ground stands as it was right up to the mouth. The tunnel
empties only the blocks of the way in that lie under ground it asks to keep, as at the stair of a
slanted mouth or in a bend, and a block that somebody built there stops the solve. A column of those
stays as it is where one of them is sand or gravel, or where sand or gravel above would be left on
nothing.

A tunnel that leaves out an approach of its own choice still answers for a road that asks to be
carried over it. Where the road is over lower ground there, the review names the stations: an
earthwork that fits the tunnel fills under the deck.

While the design stays as it is, building the tunnel and cutting its approach do not move a portal:
its station is read from the ground as it was before the tunnel, in the columns that the tunnel
holds. Another earthwork that fills the approach moves it out.

A tunnel over a part of a road has a portal at each end that the road runs on from, however deep in
the hill that end is, so the first solve gives what the cutting of the road will need. Such a tunnel
is solved again when another tunnel of the assembly is added, changed or taken away, since one that
takes the road on from the next station leaves no portal between the two. That goes by the design of
the other tunnel, and one that is [taken out](#taking-a-structure-out) counts until it is deleted.
Where that one is bored and leaves its first stations to its approach, its summary says from where
it is built. With that station as its `from` or `to` the two no longer meet by the design, and each
end goes by itself. The end of a `path`, and one at the end of its road, goes by the ground before
it. Where it faces rock that something else cuts away later, the next solve gives it a portal.

What the Areas have to hold:

* The cutting and the embankment. An outer column of an Area keeps its height, so between the
  approach and the edge of the Area there must be room to climb back to the ground: a difference of
  `h` blocks at a slope of `s` takes `h / s` columns. Without it, the earthwork stops with "The
  slopes cannot meet here".
* Where a hill is too long for one Area, a boundary between two goes where the hill stays as it is,
  between the portals and past the ground they hold.
* A cliff that stays needs `cut_slope` and `fill_slope` of at least its height, such as 32. Where the
  ground before it is already at the floor, leave the earthwork out.

An earthwork gives back the ground of a tunnel's last cutting or fill only when the change is built,
so a solve cannot read the hill that stood there. Where the design has changed and the tunnel would
read such ground, the solve stops and names a block of it. A line moved aside, a line made longer and
a type with other lamps or ribs can all stop this way. To go on:

1. Move the line clear of that ground and of the slopes beside it, solve and build.
2. Move it to where it should be, solve and build.

Another kit does not stop it, and nor does solving a road again, or raising the line of a bored tunnel
that is no wider than before. The stop goes by who wrote the ground, which the world knows once
`ae apply` has built it.

Some changes go through with no message and keep part of the old cutting: its slopes stay cut, and
where a line on bare stone is lowered, the portals can also come out other than the hill asks. This
is known to happen when a line is moved by little after a change that was solved and not built, and
when a line on bare stone is moved by little or lowered. Look over the slopes and the portals after
such a change. The same two steps put it right.

Three other cases to know:

* A tunnel that comes out into a cave asks for its approach from the top down and digs a shaft there.
  An earthwork Area that ends before the cave leaves it as it is.
* Two `std_bored` tunnels with a clear width of 5 need their lines 13 blocks apart, or their
  headwalls set one cell. A type with a smaller `portal_out`, or a `flush` portal, lets them stand
  closer.
* With `flush`, an earthwork that cuts down to a mouth can leave the lining bare for some stations. A
  headwall, which is wider than the lining, keeps ground behind it.

### Covered tunnels

A covered tunnel is a box in the ground with the ground put back over it, for a line too shallow to
bore. A type with `method = covered`, such as `std_covered`, is covered all along. One with
`method = either` is covered at each station with less cover than `min_cover` and bored at the
others, and the review names each stretch and its method. The cover that decides is a bored
station's, so it bores under a dry cave where the ground above the cave is thick enough.

The tunnel lays the clear space and the lining as a bored one does, takes the same ground, and
leaves what is over the roof resting on the box. From above the roof it takes only what goes with
the blocks that it replaces: a tree is felled whole, and snow and plants go with the block they lean
on. A two-block plant of which the floor or the roof takes one half goes whole, also where its other
half is in the clear space. None of that comes back when the tunnel moves.

The rest is an earthwork's. Solve the tunnel, then an
[Earthworks](https://github.com/AssemblyEngineers/assembly-earthworks) earthwork that lists it in
`fits`, with `areas` around the covered stretches.

```text
tunnel underpass {
  path = [[24, -42, 24], [80, -42, 24]]
  clear_width = 5
  type = std_covered
}

earthwork cover {
  areas = [{ box = { min = [16, -62, 8] max = [96, -12, 40] } }]
  fits = [underpass]
}
```

The tunnel's `formation` keeps the cells of its passage open wherever it holds them. This includes
a bored stretch, a covered stretch and the space under a carried deck. The road's own cells belong
to the road. An earthwork that lists the tunnel in `fits` neither clears nor fills the kept cells,
even under an embankment beside a road. A column can have several separate runs of kept cells, so
two tunnels can cross at different depths and one line can pass over itself.

Keeping a cell open needs no height. In each column of a covered stretch the tunnel also asks for
the natural ground where the cover over the roof is `min_cover` already, and else as much over the
highest block of its station as makes up the cover. It is counted from the roof up, so that logs,
leaves and plants are no ground. A column that asks for its ground as it is has a face on each side,
so the earthwork changes nothing beside it. One that asks for more has none, so the fill slopes
down from it.

A road in `crosses` asks for the ground under itself in each column where it stands on the ground,
whether or not it is built. There a covered station asks for the same height, directly under the
deck. A bored column repeats that height where at most 15 blocks separate the lining and the deck.
The passage stays open at any depth. A bored tunnel and the road can be built in either order or
solved together. The tunnel reads the road's saved `formation`, and a road that has none counts as one
with air under it. Under such a deck, and under one that a bridge carries, a column asks as one with
no road over it does, so that it keeps what it asked once its ground is there. It never asks for
ground up to the deck.

The ground that an earthwork put over a box reads as ground from then on, since the tunnel can't tell
it from any other. So a column that was raised keeps its height while the tunnel still stands on it,
also after the tunnel moved partly along its own columns. With `method = either`, a station that was
covered stays covered while its ground is no higher than the last solve asked for, also where
`min_cover` or the line was lowered since. It is bored again once more ground lies over it than
that, or with `method = bored`.

What Earthworks limits, it limits here:

* The earthwork stops where its surface would be in a kept cell or rest directly on one without a
  block between them. Where a collar clears the surveyed surface pinned by a face, the tunnel
  clears that cell without marking it as kept open. The approach beyond the mouth belongs to the
  earthwork.
* A row on an outer column of the areas has to be at the height of the ground there. To fit a tunnel
  [at its ends only](https://github.com/AssemblyEngineers/assembly-earthworks/blob/main/docs/reference.md#fit-a-structure-longer-than-its-earthworks),
  give each end its own earthwork, whose edge lies where the tunnel is bored or asks for no more
  than the ground.
* Sand and gravel fall into air. Where either lies 4 to 8 blocks deep over a box that needs its
  ground raised, the earthwork stops with "The soil can fall because it has no solid base".
  Sand 4 deep solves with a `min_cover` of 3 or 4, as does any depth that needs no raise.
* Some fill slopes of 2 and more stop an earthwork that is solved together with its tunnel, with
  "The work would leave minecraft:grass_block without support.", since the box that would hold that
  ground is not built yet. Use a fill slope of 1 or 3/2, or solve and build the tunnel first. Moving
  such a tunnel stops the same way.
* A covered line that climbs more steeply than the fill slope can follow stops the earthwork with
  "The slopes cannot meet here". The default fill slope of 1/3 is flatter than a tunnel that climbs
  1 in 2, which a fill slope of 1/2 or 1 follows.
* A road that stands on the ground holds it at its own height. A tunnel that carries a road and
  rises out of the ground is fitted by an earthwork that lists the tunnel alone in `fits`, since
  with both it can stop with "conflicts with ground already fixed".
* A road on an embankment over a box has to be built before the tunnel is solved. Solved together,
  the earthwork stops with "The slopes cannot meet here" or "The terrain exceeds the Fill slope",
  since a column beside the road states a height before the road's slope is there. Build the road
  first, with an earthwork that lists it alone in `fits`, and add the tunnel to `fits` after.
* With `method = either`, the ground that a road was built on counts as cover, so a station under a
  road that was built first can be bored where it is covered when the two are solved together.
* A road that holds its ground at another height than directly under its deck stops the earthwork
  with "conflicts with ground already fixed". The stop's box is at the column.
* Water over a box stops nothing in the tunnel's solve, which stops for water that would run into the
  clear space. An earthwork stops where it would have to fill standing water over a thin roof, since
  it keeps the shore by default, and where water touches a kept cell.
* Trees over the box go by
  [Earthworks' rules](https://github.com/AssemblyEngineers/assembly-earthworks/blob/main/docs/reference.md#landscape-work).

## Open waterways

A built open lock and a built weir have water running through cells that their plans emptied: the
gate openings and the chamber of the lock, up to the upper water, and the crest and the fall of the
weir. The plan sets these cells to air under a role that admits running water, so such a cell is in
place while it holds air or flowing water. Once the water has run, the next plan writes nothing,
`ae check` lists no drift there, and `ae rollback` expects the water that it finds. A source block
or any other block in such a cell is a change. A solid lock has no open waterway.

A dam that already stands in a lake is the exception. Adding a spillway to it, moving its spillway
along it, or making the spillway wider leaves water sources in the new opening, since the dam's solve
gives its lake back there. The next solve and plan take them out.

Where a weir or an open lock moves or is taken out, a water source that somebody set and that then
hangs on nothing stays, as a block does. Flowing water that loses its support goes.

From `ae` 0.5.2 on, with the sync mod 0.5.2 on the server that the plan was applied on, a rollback
accepts air or running water in every cell where the apply wrote either. It can run while the water
still drains, it can take more than one game tick, and it works for a plan that was applied before
the structure had an open waterway. A source block or a placed block in such a cell still stops it.
One limit remains. A plan that cuts a spillway's opening through a dam that already stands, as
moving the spillway does, can't be rolled back once water runs in the opening. The rollback is
refused and changes nothing. Move the spillway back or [take it out](#taking-a-structure-out) in the
design.

Three more limits hold with an older `ae` or sync mod, such as those of the release `ae-0.5.1`, or
when the server can't confirm the apply from its journal. They can also come back when the game has
turned soil that the apply wrote. In a sandbox any such block is enough. On a live server it happens
only where the rollback leaves out fewer blocks by accepting the soil than by accepting the water.
With an old sync mod, `ae` 0.5.2 can stop with `AE6020`. Where the server can't confirm the apply it
warns with `AE6021`. Where turned soil keeps the rollback from accepting the water, it can stop with
`AE6022`.

* Let the water settle before you roll a change back. While it still drains or finds its level, a
  rollback can fail with `AE6007`. Wait a few hundred ticks and try again.
* A rollback that takes more than one game tick fails over running water, since the water moves on
  between two ticks. The Engine puts at most 4,096 cells into a tick. `ae rollback` then ends with
  `AE6007`, puts back what it had taken away and can be tried again, but the water runs again too and
  the next try ends the same way. [Take the weir or the lock out](#taking-a-structure-out) in the
  design first and apply that plan.
* A plan that was applied before the structure had an open waterway can't be rolled back over
  running water. Solving the structure again by name gives it the waterway for the plans that
  follow, and does not change what was applied.
  [Taking the structure out](#taking-a-structure-out) works over running water all the same.

An open lock or a weir that was solved before it had a waterway is not stale for that reason, so
`ae solve --stale` leaves it as it is. Solve it by name and plan, for a weir `spill` with
`ae solve spill --assembly bay --component urban_infrastructure --solver weir`, and for a lock with
`--solver lock`.

## Weirs

A `weir` lets water fall from one level to the next through a walled drop. Its path is two points,
straight, along x, along z or on a slant: one where the crest starts, with the upper water just
behind it, and one in the lower water. The Y of a point only picks the water, so a path drawn from
the lower water solves the same way. `upper` and `lower` name water bodies, and without them the
water of the world at each point counts.

```text
weir spill {
  path = [[0, 64, 0], [6, 64, 0]]
  upper = head_water
  lower = tail_water
}
```

The solve sets a crest sill one block under the upper surface, so the top layer of the upper water
runs over it, and lays the crest as long as the [weir type](types.md#weir-types) says (1) and as
wide as its `clear_width` (3), which the weir can set for itself. Side walls stand `margin` (1)
blocks over the upper water, along the crest, the fall and whatever follows. Head walls on both sides
close what the canal has more in width, into ground or blocks that hold the upper water.

Where the lower water starts under the fall, the water lands in it and the weir lays no floor. The
crest stands on ground, also where lower water reaches under it, which it then replaces. Where it
starts further on, a walled floor at the lower level leads to it, up to 7 blocks long. A longer way
takes a stair of steps one down each, as long as the drop has room for them. Water spends one of its
7 blocks on every step aside as well, so a slant takes its steps sooner. A way that no stair reaches
stops the solve, which gives the length and the cure. A drop of 1 has no fall, so the water runs
from the upper water to the lower one in one go, and the lower one has to start within 6 blocks of
the first point, less what a slant spends aside.

The weir writes no water. The game makes the falling and flowing water from the upper water's
sources once the blocks are placed, and the check allows for it inside the walls and nowhere else.
The solved file declares the crest a spill, so an earthwork that lists the weir in `fits` lets water
leave the upper body there and nowhere else.

A block that somebody places in the channel of a built weir stops the next solve at its cell, and
water that flows there stops nothing. The exception is the block that stood in that cell before the
weir: it reads as ground that was never cleared, and the weir clears it again.

Grass, flowers and snow where the weir goes are taken with it, a plant of two blocks whole, and come
back once it has moved away.

Deleting a weir leaves its blocks standing, and they go on letting water over.
[Take a built weir out](#taking-a-structure-out) before you delete it. Before water has run
in the world, moving a weir or changing its levels takes its old blocks away as for any structure.

After water has run, the weir gives back the cells of its old waterway that held air before the
build and now hold flowing water. Where a floor leads to a dug lower channel the waterway includes
the row just over its first sources, across the width of the passage. The weir clears the running
water there and remembers what stood there before. The earthwork can then put its bed or bank back.
A source or a block put in the waterway still stops the solve.

* Between two channels, a narrower or wider weir, a longer floor, and an upper level one block down
  apply as before. So does a lower level one block down where the lower channel begins right under
  the fall.
* Where a floor leads to a dug lower channel, a lower `level` of that channel applies as before too.
  The earthwork that dug the channel must fit the weir, since it clears the channel's old first
  sources under the new fall. A source that no earthwork fitting the weir wrote still stops the
  solve with `water_as_stated`.
* A weir can move sideways between two dug channels, and a spillway can move along its dam.
* If a weir or an open lock moves downstream with the upper channel after water has run, the first
  plan can leave ground across the channel where the crest stood. Apply, solve again and apply the
  second plan to open the channel.
* A spillway deleted from the design stops, whether water has run or not, since the survey finds the
  weir's walls on the dam's face. [Take the weir out](#taking-a-structure-out) first.
* If the flow has spread into unclaimed cells beside the old path, moving or taking out the weir
  stops. Close the gap in the world, wait for the water there to drain, capture again and solve
  again. The check looks for water one level farther along or falling from the path. Where a source
  or a lower level of flowing water outside the path can also feed a cell, as in a river, the
  levels alone cannot tell where the water came from. The solve lets that water stand.

A weir whose water runs rolls back within the [limits of its waterway](#open-waterways).

### Limits of the water

The measurements are from Minecraft 1.20.1, taken over a source pool.

* The first cell past the pool's sources holds water level 1, the next 2, up to 7. Water gets over
  a dry crest of 1 to 3 blocks and not over one of 7 or more. Lengths of 4 to 6 were not measured, and
  by the levels water gets over them too.
* At the first column with nothing under it the water goes down and stays in that one row across the
  crest's width for the whole drop, measured to 24 blocks, with side walls or without. The walls
  therefore stand one block over the upper water and no higher.
* On a source pool the fall stops at its surface and spreads nowhere. On stone it spreads up to 7
  blocks, which is the longest floor and the longest step.
* A sill under the lower pool's surface has a source on both sides, and the game makes sources of the
  cells beside it, which a rollback leaves behind. The crest is therefore always higher than the
  lower level, and no weir cell at or under it is open.
* After a rollback a fall takes over 400 ticks to run dry.

A weir is straight and takes no line of a road or bridge. It has no gate, so it can't stop the water.

### A dam's spillway

A weir that names a [wall that holds water](#walls-that-hold-water) in `dam` is its spillway. The dam
leaves an opening from its water level up, as wide as the weir, and the weir lets water over the dam's
own blocks under it, down the lower face into a pool.

```text
wall dyke {
  path = [[0, 64, -12], [0, 64, 12]]
  type = std_dam
}
weir spill {
  path = [[-14, 64, 0], [14, 64, 0]]
  dam = dyke
  upper = lake
  lower = pool
}
```

Solve and apply the two together. The dam asks for the weirs that name it, so its solve is stale when
one is added, removed or changed, and the weir takes the dam's levels from its design and type, so
either can be solved first. Without the weir, water at the dam's level runs out through the opening.
A dam whose weir was taken out or deleted closes it again at its next solve. The earthwork can still
stop the plan, as said [above](#weirs).

The pool can be in the same plan. The dam reads the outline, `level` and `depth` of the water body
that its weir names in `lower`, as they are written. In those columns its footing, and the ground it
would hold there, end below `level - depth`, the lowest that the bed can be. Near the shore the bed
is higher, so the footing there is deeper than it has to be. Deepening or moving the pool, naming
another one and taking the weir out each make the dam's solve stale. A dam whose weir is taken out no
longer keeps clear of the pool, and may set its footing into it again. Only the footing is moved: the
dam's body stands where its batter takes it, as over a pool that is dug.

Where nothing can bear the footing that low, the dam stands as it would without the pool, and the
spillway stops and says to dig the pool first: solve and apply the water body alone, and then the dam
and its weir. Where the ground just past the pool bears higher than its bed, a wide footing joins
back into the pool from there, and digging first does not help: the stop says to draw the water body
out past the dam's footing. A dam knows only the pool that its weir names, so a weir without `lower`
stops and asks for a water body, as before.

These hold for a spillway, and a solve that breaks one stops and says so.

* The weir's path crosses the dam once, square to it, along x or z, with both points clear of the
  dam's blocks.
* Where it crosses, the dam's line is level, straight and along x or z. The opening is at least
  `thick` blocks from an end or a bend of the dam, and two openings are two blocks apart or more.
* The dam's top follows its line: `top = line` or `top_height`. A dam that stands on the ground at
  its top could not be read before it is solved.
* The dam's thickness and the columns of its faces that reach the sill add up to 6 at the most, since
  water gets over no more. A step of the upper face with the upper water over it and beside it is
  part of the lake and is not counted. `std_dam` is 4 thick.
* A pool stands at the foot of the lower face, at every column across the weir. On dry ground the
  solve stops, since the water would spread without end.
* A water_body that the weir names for the upper water stands at the dam's water level and reaches
  the upper face.

Where the weir names none, the world's water may end short of the upper face or stand lower than the
dam holds, and the solve does not stop for that, since a lake that dries out later would then lock
the structure. Where neither a source nor water that runs on solid ground stands before the opening
at the crest's level, the summary says that no water reaches the opening now and at which cell, and
the spillway stays dry until it does.

Where the dam's coping reaches out over the lake, the opening takes the coping and none of the lake's
water under it.

The `crest` and `bearing` of the weir's type do nothing here. A guide or a slot point of the dam that
stood over the opening stays where it was, so a part on it would hang in the air.

## Copy style

The authoring part offers one survey, `copy_style`. It reads a box around something built and
proposes a kit and a bridge, wall or tunnel type that draw it again along another line. It never changes the box or
the world. Nothing is written until the proposal is accepted: then the kit is at
`data/kits/<name>.aekit` and the type is an element `<name>`, both the assembly's own to edit. It
takes two settings.

- `name`, required: the name of the kit and of the type. A name that an element or a kit of the
  assembly already has stops the survey.
- `kind`: `bridge`, `wall` or `tunnel`, where the guess is wrong. The survey copies all three.
  Where a box holds two kinds, the survey
  takes the one with more blocks and names the other. Studio asks only for the name and the area,
  so there the way past a wrong guess is to draw the box around the structure alone. A caller that starts the survey itself, from the command line through `ae serve`, can
  pass `kind`.

A box need not reach the ground. Where something joined to the deck goes on through the floor of a
box, as the supports do under a box drawn from the deck, the survey follows it down over the same
area, a layer at a time, until nothing joined to it goes on below. It takes nothing else from under
the box, and it looks for the deck, and judges whether the box holds a wall or a tunnel, among the
blocks of the box as it was drawn. What already stands in the ground at the floor, with rock or soil
under it or around it, is not followed, so a box that reaches the ground is read as drawn. A shaft,
a tunnel or a well that a support touches under a floor above the ground is followed like a part of
the support. The summary, and every stop, says how much deeper a box was read. The survey never
reads a box wider or higher. It stops short where the assembly's bounds or the snapshot end, or where
the boxes would hold more than the 8 million blocks that are read. Where it then sees that what is
built goes on below, it says that the floor of the box cuts it.

For a wall, include its top and the ground on both sides. The survey follows the wall down to
its foot. It reads the front of the top as the line, with the higher ground on the left. It takes
the thickness under the coping and the steps of each face down to the footing. Where the steps
are uneven, the copy takes the nearest batter. Bands of another block become courses counted
from the top or the foot. A wall beside higher water on one side gets `holds = water`.

The summary gives the path to draw. The top follows the crest when one rise above it fits every
station. Otherwise it follows that path. Where a wall bends or slants, the survey names the
straight stretch it reads, at least 12 blocks along x or z. It tries the type on that line and
checks the wall before offering it. The summary counts blocks left out, added or drawn in
another state.

For a tunnel, include the floor, roof and both sides of a straight stretch of at least 12
stations along x or z. A mouth is optional. The survey takes the most common clear width and
height. It reads the layers of the lining, regular ribs and lights, and a portal where it sees
a built face around a mouth open to the outside. Where a bend cuts the run of ribs short, the
copy can use kit sections to keep the rings it sees. Rings may sit elsewhere on a different
stretch. It leaves out niches and side rooms. Where the lining needs a drawing, the summary
gives the `section` to set on the tunnel. Use the path in the summary with the new type and kit.

The survey chooses `covered` when most stations lack the ground a bored tunnel needs over its
roof. You can change the method. The survey tries the layout and checks the tunnel before
offering it. It counts the missing, added and changed blocks. A carriageway belongs to the road
through the tunnel. The copy draws the lining floor alone. Use `carries` for the road.

The survey looks for open space under the deck. A bridge with a roof can still have that space.
A roof over a room or a tunnel can look like a deck. Where the space is enclosed and the copy
matches fewer than 85 blocks in 100, the survey stops with the counts. The stop names two ways on:
`kind = bridge`, which Studio can't pass, or a box drawn around the structure alone.

The survey reads the blocks of a bridge in a fixed order.

1. The natural ground and what grows on it are removed, by Earthworks' natural tables and the
   assembly's `extra_natural`, with water and bedrock.
2. The deck is the widest long layer that can be walked. Copy style follows its heights along the
   middle and finds the fewest points whose steps give those heights. A level deck or an even climb
   takes two points. Where the grade changes, the summary gives the path to write. The proposed
   type can also be used on a level path. If the deck needs more than 16 points or a point at nearly
   every station, the survey stops and names where it becomes uneven. Draw the box around a stretch
   that is level or climbs evenly. Copy style reads bridges along x or z. Where the deck leaves such a line,
   on a slant or a bend, only a straight stretch of at least 12 blocks is read and the summary names
   it, and a deck with no such stretch stops.
3. What stands at most stations across the deck is its section, with a parapet where its edge
   carries something. A row one or two blocks inward that stands only where the edge is empty at
   that height is a step in the parapet. The summary names the stations and the copy runs the edge
   straight. Where the two rows stand together at even one station, the whole second row stays.
4. Everything else is read as a member along the line, a support that stands on the ground, a brace
   between two of those, a section at the supports, or a small thing that repeats and becomes a part
   of the kit.
5. Spacings and fractions of the span are recovered. A support at every n stations stays `every`,
   with `spacing = fixed` and `start` where the supports stand a fixed distance apart that no even
   spacing gives. A fixed spacing goes on to the end of the line. Where room is left past the last
   support that was found, the copy stands another there and the summary names its station. Where
   the copy could not be built with that further support, the fixed spacing is not used, and the
   supports are moved to an even one. Each leg is written by itself, at its fraction of the length,
   where the legs of a bent have room for different numbers of those further places, and where their
   lengths differ from odd to even and no one distance stands them where they were found. Supports
   whose middles stand at the same stations are written with the same places,
   and a section of the kit at supports of a fixed spacing is written with that spacing, so the legs
   of a bent and what is on them stay together on a line of any length. A line across the deck that
   no support holds, level and at every station of such a support and at no other, is part of that
   section and no brace, so a crosshead that reaches past its legs stays on them. At supports of an
   even spacing it stays a brace, which on a line of another length can stand away from them. Where
   such a crosshead goes up into the deck, with blocks under the surface that the deck's section has
   otherwise at every station of those supports and at no other, they are written into the same
   section, which then has `into_deck = yes`. One or two supports of a long span, and every support
   under an arch, become fractions. The slot of a small thing that stands at three stations or more
   gets `spacing` too, `even` where that gives just those stations and `fixed` where they are one
   distance apart.

A kit's sections and braces are turned to the way a bridge runs. What guides, supports, caps and
walls are made of is laid as the kit writes it, so where such a block points some way (a stair, a
log lying down), those parts are right for a line that runs the way the found one does, and the
summary says so.

The kit writes each block with the state it was found in, without the properties that follow a
block's neighbors. A brace has a block for each slope that a line was seen at. A slope that none was
seen at takes the block of the nearest one that was, of two the steeper, so that a longer or steeper
bridge does not stop. The summary names each filled slope, and says where a block such as a chain
cannot lie along it. Track rails on the deck are left out and counted.

A structure cannot place a block that can hold data, such as a sign, a barrel or a bed, so none of
them is read or written into a kit. The summary counts them as not copied. Where the deck then has
holes that the check refuses, the survey stops and names them as the reason.

Before a proposal is offered, the survey lays it on the line that the bridge was found on, as a new
bridge of the type would be, and runs the check of a bridge on it. A type that could not be read,
could not stand or would fail the check stops the survey with a reason that names what in the bridge
it comes from: a deck wider than 33, a support longer than 64, more than 64 braces, or a part that
nothing holds. Where nothing can be done about such a part but to leave it out, the reason says so:
take it out of the box, or draw it by hand. The summary counts the found blocks that the copy does not draw, the places where it
draws a block and none was found, and the found blocks that it draws as another block or state, with
cells for each.

Where the type laid on the found line lacks legs, or has them in another place, the summary says so
in its first line for a path of two points. Where the grade changes, the first line gives the path
and the warning follows the description of the bridge. The summary also says what was read and
what was not placed, with cells. Where a
new bridge on the found line has to write more than the type and the kit, it says so: `max_grade`
for a line steeper than 1 in 6, and `in_water = yes` where water stands beside what is built. What
stands on the road and is not of the bridge, and the paving of a street below, are named and not
copied. Where a support holds several blocks, is hollow or has an opening, the summary says what is
drawn in its place. A box that cuts what is built, at its floor too, says so. Natural blocks that
lie on the bridge, such as a road of gravel or a hedge, are taken for ground, counted and not
copied. A box with nothing built in it, or with nothing that reads as a deck, stops with a reason. A
block that the world's registry does not list stops at once with its position. So does a block of the
kit that no kit of the assembly can hold, which is one that joins its neighbors, as a fence or a stair
does, with no block pack to say how. Each such block has a stop of its own, with its name and the
place of the first.

The summary then says what a new bridge on the found line meets that the type cannot answer. The
bridge that was read has to go first. Paving under it stays, so it has to go too or be named in
`crosses`. Where the lowest block stands nearer the water, or a named road, than the assembly keeps
clear, the summary names the value of `clear_over_water` or `clear_over_road` to write in
`settings urban_infrastructure`, which holds for the whole assembly. A block that is of no leg,
footing or abutment cannot displace water, so where the copy draws such a block under the water
line, the summary counts them and says that the type cannot be solved there.

For a bridge that this component drew, solved and planned again with its own copy on the line that
the summary names, level and along x or along z, the deck, the parapet and the supports under the
water are the same cells with the same states, and ribs, cables and braces are within one block:
every block of either has one of its own kind within a block of it in the other. The plan checks
hold the shipped types to that. The pier, bent, truss and beam copies are the same cell for cell and
state for state. The arch and suspension copies of those checks differ in under 2% of their cells,
each within a block.

The flared type is not held to this. Copy style reads no shaped top of a support: it proposes a
cap in its place, and the copy leaves out the rows of the step in front of and behind each pier (20
of 1244 blocks on one bridge 49 long, each within a block of one that it draws).

What it does not do:

- It reads one straight line along x or z. Of a bridge that slants or curves only a straight stretch
  is read.
- A structure built of blocks that are in the natural tables, such as stone, andesite, sandstone,
  logs or leaves, is taken for ground there. The summary counts those that stand over open air, and a
  deck that nothing else holds stops and names the logs and leaves under it.
- It judges nothing about looks.

## Conduits

A `conduit` is a small lined passage under the ground: a sewer, a service tunnel, a drain. It takes
[the members of a structure](#the-members-of-a-structure) and these.

| Member | Type | Meaning |
| --- | --- | --- |
| `clear_width` | Integer | The width of the clear space, 1 to 65, in place of the type's |
| `min_cover` | Integer | The least solid blocks over the lining, 2 to 384, in place of the type's |
| `crosses` | Elements | Elements with the [members of a host](#members-of-a-host) that the conduit passes under |
| `shafts` | Integers | The stations that a shaft goes up from, counted from the start of the conduit |
| `drain` | `no` or `yes` | Whether it is a drain, `no` by default. A drain never rises along its path |
| `formation` | Data file | What the solver saved for earthworks, in Earthworks' format. The solver writes it |

```text
conduit main {
  path = [[24, -58, 16], [96, -58, 16]]
  shafts = [8, 64]
}

conduit branch {
  path = [[48, -58, 40], [48, -58, 16]]
  type = std_drain
  drain = yes
}
```

`type` is a tunnel type, `std_sewer` by default, of which a conduit reads
[a part](types.md#conduit-types). The path is the floor that is walked on. The conduit takes
its ground as a [tunnel](#tunnels) does: it needs `min_cover`, takes natural blocks alone, keeps
water and lava out, leaves no falling block without something under it, lines a short cave straight
through and records what it cut. It can be bored or covered.

### Junctions and crossings

Conduits whose paths meet are joined, whoever is solved first, and nobody has to say so.
[Where conduits meet](types.md#where-conduits-meet) is the rule: the clear spaces touch, or the
end of one comes up against the wall of another, at floors no more than one block apart. Each
conduit keeps its own lining and leaves open what the others keep clear. An end that meets nothing is
capped, and an end that comes out into the air, in a hillside or a cut, stays open. Move a conduit
away and both solve again and close.

From an open end the conduit needs no `min_cover` for as long as the ground over it is less, and for
at most 16 stations. It has to have its cover somewhere between its ends, or it stops and says that
it isn't under the ground.

Conduits that cross at other heights need a layer of ground or lining between their clear spaces.
Without one both stop, name each other and the place and say how far to move.

A solve asks what the other conduits of the design built, so that a block of the network counts as
its own. A block that somebody set by hand stops it: water or planks that a player puts into a built
sewer stop its next solve until they are gone. One solve after a build finds nothing to
change, and the network is current after it.

### Shafts and drains

Each station in `shafts` gets a [shaft](types.md#the-cells-of-a-conduit) up to the ground, with
the cover of the type level with it, and the ladder of the type where the type names one. The ladder
reaches from the floor to the top: the shaft stands against whichever wall of the conduit is lined
all the way, and where none is, the stop names the nearest station where one is. A shaft
stops where it would come up in water, in a roadway, in a keep box or in something built, and where
it stands on a covered stretch.

It also stops where an element in `crosses` has a block beside its roadway or in its surface at the
cover or in the 2 blocks over it, such as a wall along the edge of a road, unless the element places
that block as ground. The stop is the same before the element is built as after it, and names the
element. A shaft stays at the station that `shafts` gives it, so change the station there.

A drain's path never rises, and the solve stops at the first station that does. Where it meets
another conduit, its floor there is not below the other's. No water is placed.

### Limits

* A conduit that `carries` an element has no path of its own and is joined to nothing.
* From an open end at most 16 stations have less than `min_cover` over them, and a conduit that has
  its cover nowhere stops. A short outfall that barely gets under the ground needs a lower
  `min_cover`.
* A tunnel and a conduit that meet are not joined. The conduit keeps clear of a tunnel's solved
  blocks as of any built block, and a tunnel that is designed and not yet built is found by the plan.
* Where conduits that met move apart, a block that one of them leaves gets back what stood there
  before a conduit built there, as long as the conduit that leaves it has a record of that. It
  doesn't always have one. A conduit that closes a junction that another has left, or that is laid
  in part of the place of one that moves away in the same change, takes cells over without knowing
  what stood there before the network built. When it moves away or is taken out later, those cells
  stay as air, or as lining, where ground stood. Nothing that anybody placed is changed. The solve
  that takes such cells over, or the one after it, names how many it can tell of and a place among
  them, but it can't tell for every one. A block of which the Engine's receipts don't tell, such as one that was
  adopted, stays as the conduits last left it. To get the ground back, roll the plans back with
  `ae rollback` instead of taking a joined conduit out, which takes back all else that those plans
  built too, or fill the place by hand once no conduit stands there.
* Where a conduit that was laid in the place of one that moved away later moves off in the same
  change as that one, the first solve, plan and apply leave some of the ground as air. Run them once
  more to get it back.
* A conduit laid where another has just moved away, in the same change, can stop as running through
  a void. Build the move first.
* Deleting a built conduit that is joined to another, or was and has since parted from it, stops
  the other at blocks that the deleted one built. Roll back the plans that built it, or take the
  blocks away.
* A change to any tunnel type of the assembly makes every conduit stale, since each reads the types of
  the others. A new solve gives the same blocks.
* A type with `guides`, `points`, `sections`, `braces` or `slots` stops a conduit.

## Fixtures

A `fixtures` element stands one part of a kit, such as a lamp, a pylon or a bollard, again and
again: along a path of its own, along the line of the element it carries, or at the places of a slot
of a structure. It is a solved element with a solver of its own and not a part kind of the Engine,
so the Engine reserves no `slot` on it.

```
fixtures lamps {
  carries = arch
  slot = parapet
  part = lamp_single
  every = 8
}
```

### Members

| Member | Type | Meaning |
| --- | --- | --- |
| `path`, `radius` | Positions, integers | A line of its own, as [for a structure](#a-structures-line-and-stretch) |
| `max_grade` | Integer | The steepest climb of that line, as for a structure |
| `carries` | Element | The element whose line or slot the parts follow |
| `from`, `to` | Integers | The stretch, in stations of the host's line. Left out, it is the whole line |
| `from_at`, `to_at` | Positions `[x, y, z]` | The stretch [as positions](#ends-given-as-positions). `every` still counts from the start of the line, so parts can move within the stretch when that start moves. At a slot the saved line lies at one height, so a tie goes to the lower station |
| `slot` | Name | A slot of the structure in `carries`. It is refused beside `path`, `radius`, `max_grade`, `side` and `offset` |
| `kit` | Data file | The kit that has the part. Left out, it is the shipped plain stone |
| `part` | Name | The part to place, one of the kit's `part` entries |
| `every` | Integer | The stations from one part to the next, counted from the start of the line. Left out, it is 24 along a line and every place of a slot. With `slot` it has to be a multiple of the slot's own `every` |
| `side` | Word | `left`, `right`, `both` or `center`, the default, seen along the line |
| `offset` | Integer | How many blocks beside the line the parts stand, 0 or more. It is refused with `center`, and `both` needs 1 or more |
| `faces` | Word | What the parts face. At a `slot` of a host in `carries` with a roadway, the default is `road` for [the roadway](#parts-that-face-the-road). Elsewhere it is `line` for the way the line runs |
| `road_within` | Integer | When parts face the road, how far from a place a roadway may be to count, 1 to 64 and 8 when left out. When they face the line it is not read, and the summary says so |
| `link` | Name | A role of the kit for a run of blocks between neighboring parts, such as a wire. Left out, there is none |
| `keep` | Boxes | Boxes that no part and no run enters |
| `remove` | Word | `yes` [takes the built fixtures out](#taking-a-structure-out). Left out, it is `no` |
| `solved` | Data file | What the solver saved. The solver writes it |
| `formation` | Data file | What an earthwork that lists the fixtures in `fits` reads. The solver writes it |

Following a line with `side` and `offset` takes a host with the [members of a host](#members-of-a-host),
such as a road. A bridge has no line of its own to give, so follow its slots, or a `path`.

### Where parts stand

Along a line, a part stands on each station that `every` divides, one block over the height of the
line and `offset` blocks to the side. Its forward is the way the line runs there, so a part's arm
along its `right` reaches across the line. So without `faces = road` the arm of a `lamp_single`
reaches to the right of the line on both sides of it: toward the line from the left side and away
from it on the right. On a diagonal the line is walked one side at a time, so
the parts there face one of two ways. A place beside the line that lies outside the assembly
is skipped like any other that cannot be used. So is a place on a bend too tight for the offset,
where no line can be laid past it, and the places away from the bend stand.

At a slot, a part stands in each place that `every` divides and moves with the structure. Where
the structure's own block fills the place, the part stands in the first free block over it, at most
3 up. A slot with `side = both` gives the two slots `_left` and `_right`, and `slot` without either
uses both.

Leave `faces` out at a bridge's parapet to turn the arms of lamps on both sides toward the deck.
At a slot of a host with a roadway, this is the default. Where neither side has roadway in reach,
the named part stands facing the way the slot faces. A slot on a wall with no roadway also keeps
that facing. Write `faces = line` to keep the slot's facing throughout.

This change takes effect when the fixtures are solved again. An assembly with saved lamps keeps the
blocks it had until then. A new solve can turn the arms and give back their old cells in one plan.

A solve sees what is built and the structure in `carries`, built or not. Of a road that saved no
[lanes](#members-of-a-host) it sees beside the line only what is built, and keeps parts and runs out
of the clear height over its whole width. A part planned together with a road, a bridge or other
fixtures that are not built yet does not see them. Where two of them want a cell, in one design file
the element written later takes it. If their blocks differ, both get the warning `AE3006`, unless
one names the other, as fixtures name what is in their `carries`. The same block from both gives no
finding there. Across two files the plan stops with `AE3004`, whatever the blocks. So build the
other element first: leave the parts out of the design until it is built, then add them and solve,
and they skip the places it takes. Two fixtures elements that come near each other are built the
same way, one after the other. If one plan has already built both, roll it back, put `data/` back as
it was before they were solved, and build them one at a time.

As for a bridge, a block that somebody changes in a cell of a part or a run, once a solve of it has
been accepted, stops the next solve with `This block changed since the Saved solution was accepted`,
which names the block and the cell. A `keep` box or another spacing does not lift it. Put the block
back as it was, or roll back the plan that built over it.

Water is not such a change. A part or a run that has been waterlogged or dried counts as unchanged,
and so does its cell where water stands now, as after a post is broken in a flooded ditch, and the
next plan puts the part back. A broken part that stood in air is put back too. One that stood in the
place of ground or of a plant and was broken dry stops the solve until that block is back in its
cell.

A plant that water washes away, such as grass or a flower, counts as air once water has come to its
cell: what is given back there is water, and neither half of a tall one. While the cell is dry the
plant is given back.

The water around parts is planned by the [rule for supports](#supports-in-water). A block that can
be waterlogged, such as a fence or bars, is written waterlogged where the game would make a source
of its cell, as for a post sunk into a causeway with water on both sides, and a cell that a plan
empties is written as water where the game would fill it. A part around which water has since risen
stays where it is, and one that was waterlogged leaves its water behind when it is taken away. A new
part still takes no place that holds water.

Water that could pour out never stops fixtures. A new place where a block of the part or of its run
would be a new source with a way out is left out as `would_pour`, and the rest of the line is placed.
A part that stands already keeps the water it stands with, whatever has been dug beside it since.

A structure does not know what stands on it. When a bridge with parts built on it moves, one
`ae solve --stale` solves both: the bridge's review counts the blocks of the parts that would lose
what holds them, the fixtures' solve takes the parts from their old places with the snow and the
plants that rest on them, and one plan moves both. Accept the two together. With only the bridge
accepted, `ae plan` refuses, since the fixtures are stale.

A structure never replaces a block that somebody else built, so it asks the Engine who built a block
that stands in its way. Where an element that follows the structure did, as fixtures do through
`carries`, the structure takes the cell and the fixtures give the block up in the same plan. Where
the Engine knows which block stood in such a cell before the design first built there, the structure
reads that block, so the ground under a lamp or a bollard comes back once the structure moves on.
Otherwise, and for a half of a plant of two blocks, it reads the cell as air, or as water where the
part's block holds water. Fixtures ask the same of a cell that their host empties, so that a lamp
can come down to where a deck was. A bridge or a wall with parts on it, or a tunnel with parts in
its bore, is so raised, lowered or moved with one `ae solve --stale` and one plan. Where that solve
is accepted and the plan is not applied, or applied in part, the next one goes on from what stands:
a cell that the parts' accepted solve claims, and in which the host's block still stands, is read as
one that the host has yet to give up. A part whose new place is still rock or soil that the move
takes out, as where a tunnel moves sideways, is skipped as `overlaps_built` until that plan has been
applied, as parts planned with a new tunnel are. Anybody else's block still stops the solve and is
named. A lock takes no block over, and holds what is bound to it to [its own rules](#locks).

The Engine knows who built a block from what `ae apply` records. Where it cannot tell, a move that
puts a block of the structure where a part stands, as a raised deck does, stops the structure's
solve at `cells_allowed`, or with no layout because the part is
`neither known natural ground nor named in crosses`. Such a move takes two plans: one that takes
the parts away with a `keep` box over them, which takes the
[snow and plants](#why-a-solve-stops) on them too, and one that moves the structure and places them
again. A new place over a block that is still built is then skipped as `overlaps_built` until the
plan has been applied and the fixtures are solved again.

A block that somebody put on a part, such as a torch on a lamp, is counted in the fixtures' review
in the same way when the part goes, and the plan judges it.

At a slot, a cell that the structure's plan clears is the structure's too, such as where a bridge
cuts back a tree over its deck. A part that would use it is skipped until the structure is built and
solved again. So it is beside the line for a row with a place in one of the structure's blocks. Any
other row beside the line sees such a cell as it stands: a part may take ground or a plant there that
the structure will clear, and a run through one is left out until the structure is built.

A part may take the place of air, of natural ground and of plants, and of nothing else. Its lowest
blocks each have to stand on a block that carries them, of the host or of the world. Every block
carries, one of a kind that the extension does not know too, such as a barrel or a mod's crate.
A block that is waterlogged carries as a dry one does, and only a part that would itself stand in
water, or on open water, is skipped as `in_water`. These carry no part:

* air, water and lava;
* plants, snow layers, leaves and vines, but not logs;
* a block with nothing to stand on: a carpet, a torch, a rail, a button, a lever, a pressure plate,
  a sign, a banner, redstone wire, tripwire, coral, a crop, a cobweb, powder snow, a portal, fire,
  crimson and warped roots, nether sprouts, the light block, the structure void and the like;
* a block that gives way: one that the Engine's registry has as replaceable, such as a mod's grass
  or fluid;
* a bottom slab, and stairs that are not upside down;
* farmland, which would turn to dirt, a piston that faces up, which would push the part, and a
  shulker box that faces up, which the part would keep shut;
* an anvil, the dragon egg and suspicious sand and gravel, which fall. Gravel and sand are natural
  ground and carry, and concrete powder carries as they do where it rests on something.

A dirt path turns to dirt under a part, as farmland does, and carries all the same: parts have
always stood on it, and leaving it out now would take built ones away at the next solve.

A part whose lowest block needs the block under it, such as a torch or a lantern, also needs that
block to have a full top. Such a part is not stood on a chest, a bed, a door, a chain, a cauldron, a
hopper or another block of the game with no full top. Natural ground, the full blocks that people
commonly build with, walls, fences, panes and bars carry it as they carry any part, and a block of a
mod is taken to have a full top.

A part whose lowest block is a plant, such as a flower, a sapling or a crop, needs soil under it,
which the Engine does not say. It stands only on natural ground, the full blocks that people
commonly build with, walls, fences, panes and bars. A plant of a mod is not told from other blocks.

The solver asks the Engine whether a block gives way only of a block of the world that is not one of
those last named. It does not ask where the element's last accepted solve put a part that is built,
so such a part stays when somebody swaps the block under it for a mod's replaceable one. A part that
the last accepted solve has not there, as after a solve with another `every` that was never built,
or any part once the saved file is damaged, is judged anew and can be taken away. The solver also
asks this of what is under concrete powder. Where nothing holds up the ground there, as on a build
that floats, the Engine does not say, and the block carries. A block that somebody uses is judged by
what a part does to it: a part over a chest, a bed or a door does not change it, so it stands there.
A post at its foot, as of the shipped kits, leaves a chest and a bed usable, and a full block there
would hold a chest's lid shut. Keep parts off such a place with a `keep` box. The check row asks by
block id alone, so it passes each block that the solver stands a part on.

A part that takes a block of the ground asks what stood or hung on it. A plant that would be left
with nothing to hold it is cleared. Any other block there, such as a torch, a rail or a ladder, keeps
its ground, and the place is skipped. Two things count: what the Engine's `stranded` says would be
left floating, and the blocks that need that block next to them, whatever else they touch. Those are
told by their ids: what stands on it, such as a rail, a carpet or wheat, what hangs under it, such as
a lantern or hanging roots, and what is fixed to its side, such as a wall torch, a ladder or a vine.
A block that the element built itself, such as a post of the line before it moved, counts as
nothing.

A place that cannot take its part is skipped. No other part moves for it. The solved file holds the
reason, and the review counts them. A plant that would go with the part is held to the same boxes,
protections and roadway as the part is.

| Reason | Why the place is skipped |
| --- | --- |
| `tight_bend` | The line cannot be laid at the offset there, past a bend that is too tight for it |
| `outside_site` | A block of the part would lie outside the assembly |
| `keep_box` | It would lie in a `keep` box |
| `protected` | It would lie in a protection |
| `in_roadway` | It would lie on the roadway, or in the clear height over it |
| `no_roadway_there` | With `faces = road`, neither the part nor its `else` fits the sides of the place that have roadway |
| `no_room` | The host fills the place and the 3 blocks over it |
| `no_blocks` | The part that stands there, named by `part` or by an `else`, has no blocks |
| `in_water` | It would stand in water, or on it |
| `would_pour` | A block of it would be a new source of water that could pour out |
| `overlaps_built` | It would replace a built block, or use a cell that the host sets or clears, unless the host takes down a block of its own there |
| `in_tree` | It would replace a log or leaves of a tree |
| `holds_block` | It would take a block that another, which is no plant but a vine, stands on or hangs from |
| `overlaps_part` | It would overlap a part placed before it |
| `no_bearing` | A foot of it would stand on nothing that can carry it |
| `meets_block` | For a run only: it would meet a block or a part |
| `no_gap` | For a run only: the two tops are side by side at two heights, with no column between them |

Along a line, the roadway is known only where the line is carried by a road, and a `path` is not
checked against any road. At a slot, a written `faces = road` checks all parts and runs against
the roadway. With the default, a part that reaches to neither side, such as a bollard, keeps its
blocks as with `faces = line`.

Where the host of a slot fills a place, the part stands on top of the host's blocks, up to 3 blocks
higher. So does a part beside the line of a host that saved [its lanes](#members-of-a-host), such as
on a raised walk or median. Beside such a line every part, arm and run keeps out of the host's blocks
and can stand on them, built or not, as over the built host.

### Parts that face the road

When parts face the road, what stands in a place depends on the sides of the place that have roadway. The
sides that a part reaches to come from its blocks: those left and right of the blocks it stands on,
seen along its forward. So a lamp with one arm reaches to one side, a lamp with two arms to both, and
a bollard to neither. The rule reads the blocks and not the part's name, so it holds for a sign, a
signal or a banner in the same way.

| The part reaches to | Roadway on both sides | On one side | On neither |
| --- | --- | --- | --- |
| Neither side | Stands | Stands | Stands |
| One side | Stands, turned to reach to one of them | Stands, turned to reach to the roadway | Gives way |
| Both sides | Stands | Gives way | Gives way |

The last column applies when `faces = road` is written. With the default, where neither side has
roadway, the named part keeps the slot's facing without trying its `else`.

A part that gives way is replaced by the part that the kit names in its `else`, which is judged by
the same rule, and so on. Where the last of them gives way too, or the `else` leads back to a part
already asked, the place is skipped as `no_roadway_there`. With a shipped kit and
`part = lamp_double`, a two-armed lamp so stands between two roadways, and a `lamp_single` that
reaches to the road at an outer edge. A part with no blocks leaves its place out as `no_blocks`, so
an `else` can name one.

With roadway on both sides, a part that reaches to one side turns toward the host's line, where that
line is roadway and the place is not on it. Otherwise it turns to the nearer roadway, and with both as
near it keeps the side it has. So a lamp with one arm in the middle of a median may turn either way,
and drawing the line the other way can turn it around. Lamps with two arms are meant for a median.

The roadway is that of the one element in `carries`:

* of a host that saved [its lanes](#members-of-a-host), those columns and nothing else, at a slot of
  it too, and none when it saved that it has none;
* of a road that saved no lanes, its width about its line;
* at a slot of a structure that carries a road, that road's;
* at a slot of a structure on a path of its own, the deck that can be reached from its line without
  crossing an edge.

Where the host saved no lanes, the columns of a slot's own places are no roadway at that slot, so a
part can stand at the edge of a deck with no wall. Its arm still has to pass over the clear height: a `lamp_single` of a shipped kit,
whose arm is 3 blocks over its foot, is skipped as `in_roadway` on such a deck.

A side of a place has roadway where a straight line from the place, across the host's line, meets
some within `road_within` blocks that is no more than as many blocks higher or lower than the place.
Where the host's line is itself roadway, the side toward it has roadway at any distance and height,
as for a place outside a corner. The line of a host with lanes is roadway at a station whose column
is a lane, so a line down a median is none. So a median gets two-armed lamps where roadway of the one host is
within reach on both sides of it, and so does a place inside a bend or a hairpin that another leg is
within reach of. Between two roads, or two bridges, each element of fixtures sees its own one. A
`path` without `carries` has no roadway, so no part with a side stands beside it.

A part checked against the roadway is skipped as `in_roadway` if a block would stand in it or in
the clear height over it. When the default at a slot leaves places out for this reason, the summary
names `faces = line` as the way to keep them. An arm counts, so a lamp beside a road stands far enough off for
its arm to end short of the roadway or to pass over the clear height. On a climbing deck a few places
are skipped so, where the deck under an arm is a step higher than at its post and the arm hangs in
the clear height.

### Earthworks over parts

The solve saves a formation beside the solved file, as a bridge does. It claims the cells of the
parts and runs, so that an earthwork surveys them as what was there before, and it holds the natural
ground under each part's foot. So an earthwork that lists the fixtures in `fits` is solved again over
what stands, keeps the ground under them and plans nothing new. Solve the fixtures before the
earthwork that lists them.

A foot is not held where the earthwork would have to dig to hold it: where natural ground stands
over it in a cell that no part takes, as under the roof of a cave, and where a part is dug into a
bank that stands higher than the foot beside it. Nothing then stops an earthwork that levels ground
below that foot.

An earthwork has to list each element that stands in its areas. Parts on a bridge stand on the
bridge's blocks, so both are listed, as in `fits = [arch, lamps]`. An earthwork that fits only the
bridge stops at the lamps in its areas with a built block that it does not know.

A part on a built block holds no ground, since the element that owns the block answers for what is
under it. A road or another structure of natural blocks, such as stone or dirt, cannot be told from
the ground. An earthwork that fits both such a road and parts that stand on it stops, since a height
`conflicts with ground already fixed`. Keep the parts off the road with a `keep` box over it. Parts
that follow the road with `carries` beside it need none. Parts on a walk or median of natural blocks
stand on the road all the same, and an earthwork that fits both stops at them. Build such a walk of a
block that is not natural ground, such as smooth stone, or keep the parts off it.

### Runs

With `link`, a run of the named role joins each part to the next one on its side, from the highest
block of one to the highest block of the other. It sags one block for every 16 stations between
them, at most 3. Where the sagging run would meet something, the straight one is laid, and where that
does too, the run is left out with its reason. There is no run across a skipped place. A run passes
through air only, so it clears the ground.

Low parts lose most of their runs on a slope: a run from one top to the next enters the ground that
rises between them, so chains between bollards are left out where the line climbs, while parts 3
blocks high or more keep their runs on gentle and steep slopes alike.

### The slot points of another host

A slot's places are saved in the solved file of the structure that has the slot. So a structure of
another extension needs a data file member named `solved` for its parts to stand at its slots, one
that holds a file in [this format](formats.md), written with `SolvedWriter`. A `slot` that
names a host without such a member, or a name that the file does not have, stops the solve, which
says which slots there are. A slot that the file has with no place stops it too, and says that the
slot has no places. A host without the file, a road for example, can still be followed with
`side` and `offset`, for which it declares what any [host](#members-of-a-host) declares.

Once a slot has no place left, the solve of a built row at it stops, so its parts stay.
[Take such a row out](#taking-a-structure-out) with `remove = yes`.

`HostSlots.read` in the Engine part reads such a file without knowing what it was made from. It gives
the slots with their places, each a station, a position and the way the structure faces there, the
[lanes](#members-of-a-host) and the forms that set the host's blocks. Whatever reads a host this way declares a `Read.OfDigest` of it
and saves the digest, so it is stale once the host's file changes.

### What the solve saves

The solved file holds the blocks of the parts and runs, the plants that are cleared and the ground
given back where a part no longer stands. The lowerer lays those blocks, reads no kit and refuses with
`stale_solution` when the element, the host or the kit changed. The solver keeps the ground it covered
in `data/stores/urban_infrastructure/<name>/ground.aeground`, as a bridge does, so a part that moves
gives its ground back, and [after a rollback](#accepting-and-building) both files are put back.

The places are the file's [support records](formats.md), with entry 0, the kit's part as their
name, the station and the side. A run that was left out has entry 1, the role of `link` and the
station of its first part. `ae plan` reports the parts placed and skipped and the runs left out, in
`reports/urban_infrastructure.fixtures.json`.

The finished blocks go through the [check](#check), with two rows of their own: every part stands on a
solid block, and every run meets a part at both of its ends. No part takes a block of the host.

A solve over a host that is already built reads the blocks standing there as built. Where the host
has moved since, a place over its old blocks is skipped until the new host is built and the fixtures
are solved again.

[`tests/fixture_fixtures.py`](../tests/fixture_fixtures.py) places pylons, bollards and lamps,
[`tests/fixture_fixtures_earthwork.py`](../tests/fixture_fixtures_earthwork.py) solves earthworks over
them once they are built, and [`tests/fixture_staleness.py`](../tests/fixture_staleness.py) checks that
moving a bridge solves its lamps again.

## In Studio

The Studio module adds one toolbar group, and each item is also an action in the command palette.

| Item | What it does |
| --- | --- |
| Bridge | Draws the path of a bridge, or picks a road for it to carry and the stations it spans |
| Wall | Draws the path of a [wall](#walls), or picks a road for it to carry and the stations it spans |
| Tunnel | Draws the path of a [tunnel](#tunnels), or picks a road for it to carry and the stations it covers |
| Culvert | Draws the path of a [culvert](#culverts) along the water. It picks no road |
| Weir | Draws the path of a [weir](#weirs), between two waters or over a dam |
| Conduit | Draws the path of a [conduit](#conduits), or picks a road for it to follow and the stations it covers |
| Fixtures | Draws a line for [fixtures](#fixtures), or picks a bridge or a road to put them on, and the stations they span |
| Kit | Opens the kit of the selected structure or fixtures. With none selected, it runs Studio's New kit |
| Copy style | Surveys a built bridge, wall or tunnel into a kit and a type of the assembly, as [Copy style](#copy-style) says |
| Section | Adds a section to the kit of the selected structure or fixtures. With none selected, to the open kit |
| Solve | Solves the selected structure or fixtures |
| Solve stale | Runs Studio's solve of everything out of date |
| See into tunnel | Opens the profile of the selected tunnel or conduit and sees through the ground to it |

Kit and Section act on the kit the element uses, whether its design names it or it is the default.
A kit of a locked library, as the shipped kits are, opens read-only, and Section says why it can't
add to one. Studio's own New kit still makes a kit while an element is selected.

Copy style asks for the name of the kit and the type, with the first of `style_1`, `style_2` and on
that is free filled in. With elements selected it also asks whether the box goes around them or is
drawn, and otherwise the box is drawn. Studio learns where a structure is from its solve, so the box
is drawn unless you say otherwise while a selected structure has no solved file. Studio runs the
survey, with its progress and Cancel, and opens the proposal for review: the kit opens read-only in
the kit editor, the type shows as text and the survey's notes are under Details. The survey guesses
the kind of structure and reads bridges and walls. The type goes into the design file of the
selected element, or else the assembly's first design file, or `styles.ae` in an assembly with none.
Copy style can be chosen again once the proposal is accepted or rejected. Once it is accepted, a
bridge that was the one bridge selected when Copy style began is offered the new type and kit, as a
change to review. A copied kit draws the deck of the width it was copied from, and the offer says so
where the bridge needs another. A survey that stops says why beside Show, which shows the place.

Studio's run widget offers the same Solve for the selected structure or fixtures, and says how its
solve stands: Needs solve, Solving, Solve stopped, Solve failed or Solved. With nothing selected it
solves the structure that was selected last, solved or not. A solve belongs to the element it was
started for, whatever is selected while it runs. A failure stands until the next solve of the
element, or until its solved file is found in another state than while the failed solve ran. The
reason of a stop is in Studio's message of the stop, and Details in the widget's options opens the
rest of it.

Selecting a solved structure draws its last solve over the views, in layers of the key, and along
its line in the profile. A structure that changed since its solve is drawn muted. All of it comes
from the [drawing section](formats.md#drawing-section) of the solved file. A solved file that
cannot be drawn says why in the Inspector: it is larger than 512 MiB, unreadable, damaged or of
another version.

| Layer | What it shows | Drawn of |
| --- | --- | --- |
| Clearance | The clear height over each road and water below, in the conflict color where it is less than the `clear_over_road` or `clear_over_water` that the design writes now, or, where it writes none, than the one the last solve used | Bridges |
| Supports | A box on each leg. Moved and left out ones are told apart, and a click on one that was left out takes the camera to it | Bridges |
| Faces | The dashed line that an earthwork slopes away from | Bridges, tunnels, conduits, walls, culverts, locks, weirs |
| Openings | The outline of each box that the earthwork keeps empty | Tunnels, conduits, culverts |
| Cover | A line over the lining, as high as the ground that counts as its cover, with the figure where there is least. Over a cave it lies below the surface. A stretch with no block to spare over `min_cover` is dashed and has its own figure | Tunnels, conduits |
| Protection | The dashed outline of the box that is proposed for a bore | Tunnels with `guard = bore` |
| Fixtures | A diamond around each part that stands, from its lowest block to its highest | Fixtures |

Of a tunnel or conduit the profile shows the lining, the floor, the ground over it, the least ground
it is to have, and a marker for each thin stretch, portal, rib, shaft and junction. Of a wall it
shows the top, the footing and the ground in front and behind, at the height at which the wall
holds it, so a side that the wall holds nothing on has no ground line. Of a culvert, lock or
weir it shows the top of the floor or sill and the water along the line. Of fixtures it has a
marker for each part that stands. See into tunnel, in the toolbar, opens the profile and lets the
preview see through the ground to the selected one, until another structure is shown.

A new bridge takes either form. Placing points gives it a `path`. Picking a road gives it `carries`,
and two stations narrow it to the stretch between them. Studio does not finish a new bridge with
neither, and takes no pick while points are placed. Once a road is picked it asks for the stations:
type them, or point at them on the road in the 3D view. Finish takes the whole road, and writes
neither end. Pointing at the second station finishes a new bridge at once, while new fixtures wait
for Finish. On a new bridge or new fixtures, picking another road drops the stations given for the
one before, although Edit range still shows them. New fixtures moved to or from a bridge keep theirs.
A road of more than 65,536 stations can only be typed. Studio takes no points while it asks, and
points placed after the stations are refused at the finish. Remove the points to keep the road. To
draw instead, remove them, clear the pick and place them again.

For a new bridge or new fixtures on a road, the two stations are saved as
[`from_at` and `to_at`](#ends-given-as-positions), the cells of those stations on the road, so that
the stretch stays over the same ground when the road before it changes. The tool saves `from` and
`to` for both ends where no position can say them: on a road whose line it can't read (more than
65,536 stations, or a line that can't be laid), for a station past the end of the road, for a
station where the road passes over itself at one height, since a position there stands for the
earlier pass, and for fixtures on a bridge.

A saved bridge keeps its form. On one with a path, the tool takes a new path and refuses a road and
stations. On one that carries a road, it takes another road or new stations and refuses a path and
an empty pick. A bridge moved to another road keeps its ends, which the tool can't take away, so
type the stations again when the new road is shorter or you want another stretch. Saved positions
resolve on the new road, and stop the solve when they are more than 16 blocks from it. To change the
form, delete the bridge and place a new one.

A saved bridge or saved fixtures also keep the form of each end: one given as `from` or `to` stays a
station, and one given as `from_at` or `to_at` stays a position. An end that is left out takes the
form of the other, and is a station when both are left out. The tool reads a position from the line
of the road, so it takes stations for such an element only after its road is picked in the tool, and
never for fixtures at a slot. Where it can't write a position, it refuses the stations and says why,
and you type the position in the Inspector or the text. It writes both ends of a stretch or neither:
once it has taken stations, it also refuses a pick that it couldn't write them on, such as a bridge
for stations typed on a road, and stays as it was. Cancel the tool and open it again to make that
pick. The tools don't show the stations that saved positions stand for, since the tool API gives a
range no starting value. The summary of a solve names them.

A new wall takes either form too, and its stretch is saved as a bridge's is. A saved wall keeps its
form in the same way. One that has no line yet takes no road when it has a `top`, a `top_up`, a
`top_height` or a `radius`, since a carried wall ends directly under the deck.

A tunnel is placed as a bridge is, one tool for every tunnel type, and takes the two forms, the
stations and the saved forms of an end that are said above. A point of its path stands at the height
of the floor, the block walked on, and on a picked road the tunnel follows the road's line. A new
tunnel on a path gets `clear_width = 5`, since `std_bored` names no width and a tunnel with a path of
its own stops without one. On a road it gets none and takes the road's. Either gets the default type
and kit. A saved tunnel with a path keeps what it writes, and gets a `clear_width` with a new path
only where it writes neither one nor a `type` that might. It takes no road when it has a `path` or a
`radius`; its `clear_width`, `section` and `type` can stand beside `carries`. A point is picked where
you click, so a tunnel drawn on the open ground stops for want of cover until you lower it in the
Inspector or the text.

A saved bridge that has no line yet takes no road when it has a `width`, a `section` or a `radius`,
and no path when it has an end of a stretch, as a station or a position. No bridge takes a road that
it `crosses`. Studio says why the tool refuses a pick. An open tool sees the design as it was when
the tool was opened.

New fixtures take one of three forms, one at a time, refused as a bridge's are. Pick elements has a
selection for a `structure`, which is a bridge, and one for a `road`.

| What you do | What is written |
| --- | --- |
| Place points | `path` |
| Pick a bridge | `carries`, a `slot` of the bridge, `every = 8` and `faces = road` |
| Pick a road | `carries`, `side = both`, `offset = 5`, `every = 8` and `faces = road` |

Which slots a bridge has is only in its solve, so solve a bridge before you pick it. The tool writes
`slot = parapet` where the bridge has a slot of that name or one for each side, and else the first
slot of its solve, such as `chord` on a `std_truss` bridge. It refuses a bridge that is not solved,
one whose solved file it cannot read, and one without slots, such as a beam bridge under a road that
lays its own deck, where fixtures with a `path` of their own work instead. The tool API has no list
to choose from, so choose another slot in the [Inspector](#the-inspector).

Stations narrow a picked bridge or road: `from` and `to` on a bridge, and `from_at` and `to_at` on a
road. On a road, and on a bridge that has a `path` of its own, they can be typed or pointed at in the
3D view. A bridge that carries a road gives nothing to point at, since the tool can't read the road's
heights from it, so type its stations.

New fixtures also get `part = lamp_single`, which both shipped kits have, so that they can be solved
at once. Its arm reaches to one side, so beside what was picked they get `faces = road`, and the arm
reaches to the roadway. An offset of 5 is the first from which that arm ends short of a road 7 blocks
wide along x, z or a diagonal, so the lamps stand beside such a road or a narrower one. Beside a road
on another slant some places need 6. On a wider road the places are skipped as `in_roadway`, and the
review says so. On a picked bridge or road they get `every = 8`. Left out beside a road it is 24,
and a short stretch of stations might hold no part at all. Change any of these in the Inspector or
the text.

Saved fixtures keep their form, and the tool does not change a `part`, `slot`, `side`, `offset` or
`faces` that they write, or give them an `every`. With a `path` they take a new path, at a slot another
bridge, and beside a road another road. Their ends stay when they move. The other bridge need not be
solved or have the slot that they write, which the solve and the Inspector then say, but the tool
refuses one that is solved without any slot.

### The Inspector

For a selected bridge or fixtures the module adds one section to Studio's Inspector, Structure,
under the element's name and above the settings, which stay Studio's own controls. Its one setting
is the [slot](#slots) of fixtures.

It begins with whether the structure is solved and up to date, not solved yet or in need of a
solve, with Solve beside the last two. Where the kit's file is no longer the one that the solve
used, the line says that the kit changed. Of the other inputs the solved file holds digests of
what the Engine read, which Studio does not give, so the line cannot tell a changed type, host or
setting apart.

For fixtures at a slot, a list comes next of the slots that the structure they carry had at its last
solve. A slot on both sides is offered as `parapet` and as each side. Choosing one proposes the
change to the design for your review. A written slot that the structure does not have stays
selected, marked as not on it, until you choose another. Where the structure has no slot, is not
solved, has a solved file that Studio cannot read or is no longer in the design, the section says
that instead. A road or structure of another extension gets the same list when it saves [its slot
points](#the-slot-points-of-another-host), and else the section says nothing about slots. Studio
does not say whether the solve of an element that is not selected is up to date.

Then comes what the last solve did:

- Each support of a bridge that was moved or left out, or that stands on its cap because the ground
  takes its legs, in the sentences of the review, with Show, which moves the camera there and marks
  the station in the profile. A support on its cap is drawn and listed as one that stands. The solved
  file does not say why one was moved, so only the review gives that reason.
- The places and runs of fixtures that were left out, those of one reason together, by station, with
  the side where only one of two is left out. The solved file does not say where they are in the
  world, so they have no Show.
- The stations where supports stand, or how many places take a part.
- What a structure carries, from which station to which while the solve is up to date, and the
  sections of the kit of a bridge on a path of its own, which its `section` setting can name.

Long lists fold behind Show all. It does not count the spans or give their lengths, which the solved
file does not hold. The review of a solve gives their number and the longest. A solve that stops is
told by Studio itself, with its box, so the module does not repeat it. A selected bridge type says
that it is edited as text.

The words for each reason are in
[`ReasonWords`](../authoring/src/words/java/urban_infrastructure/words/ReasonWords.java) and the
sentences for a support in
[`SupportWords`](../authoring/src/words/java/urban_infrastructure/words/SupportWords.java). The rule for
the middle station of a support, which those sentences name, is in
[`SupportStations`](../authoring/src/words/java/urban_infrastructure/words/SupportStations.java). The
build compiles all three into the authoring and the Studio jars, so a bridge's review and the
Inspector say the same of a support. Where the review names what is in the way, or the number and
type of a `max_span`, the Inspector says `a road`, `something built` or `the type’s max_span`. The
review of fixtures counts the reason tokens, and only the Inspector puts those into words.

[`StructureTool`](../studio/src/main/java/urban_infrastructure/studio/StructureTool.java) holds the
table of tools. A kind of structure has a row for its tool, and a test fails when the Engine part
publishes a kind with no row.

### Testing the Studio module

The module has three layers of tests.

| Layer | Command | What it needs |
| --- | --- | --- |
| Headless | `./gradlew :studio:check` | What the build needs, without Studio, the Engine runtime or a display |
| Screenshots | `./gradlew :studio:studioScreenshots` | An installed Studio and the [Engine runtime](#provision-the-engine-runtime) |
| Discovery | `./gradlew :studio:studioDiscoveryTest` | Studio installed at the pin and the Engine runtime |

The headless tests are in `studio/src/test`, and `check` and CI run them. They start the module in
the testkit's context and hold its contributions, its actions and its clean close. `TokenLint`
reads the Java sources, and `ResourceColorsTest` reads the resources, so that neither writes a color
out. A case for an overlay or a profile reads a solved file that is checked in, and `tasks.test` in
[`studio/build.gradle`](../studio/build.gradle) lists that file as an input.

The other two are in `studio/src/hostTest` and run by hand, since CI has no Studio. They open
Studio's workspace off screen and show no window. Name the Studio checkout with
`-PstudioCheckout=<path>`, or keep it beside this one as `../assembly-studio`, and run
`./gradlew :installDist` in it first. The clone that
[provisioning](#provision-the-engine-runtime) leaves in `build/integration/assembly-studio` is at
the pin, which is `studioInstaller` in [`gradle/engine-runtime.json`](../gradle/engine-runtime.json).
A run that lacks what it needs of Studio is skipped and says why. The build still passes, so read
the output before you count a run as done.

```sh
./gradlew :studio:studioScreenshots -PstudioCheckout=../assembly-studio
./gradlew :studio:studioDiscoveryTest -PstudioCheckout=../assembly-studio
```

Run the screenshots and attach the pictures to a change that alters anything the module shows: a
toolbar item, its title or icon, a pane, an inspector section, an overlay layer or a profile. They
are written in dark, light and high contrast to `studio/build/screenshots`, which each run empties
first. A new picture is a case in a class whose name ends in `ScreenshotTest`. It opens
`HostWindow` in each theme and writes through `Screenshots`.

Run the discovery test after a change to [`component.json`](../component.json), to what goes into the
component jar, to the module's entry class, to what the fixture world installs or to a Studio pin. It
builds the jar and checks that Studio finds the module in it and loads it after Earthworks.

The discovery test copies the fixture world under `build/fixture`, which the run names in
`AE_URBAN_INFRASTRUCTURE_FIXTURE`. Studio's own tests read the same variable, but the pinned Studio's
tests expect a site in the form from before worlds there. Give them one that version 0.2.0 built.

`studioHostTest` runs every host test. Besides the two above, those place bridges and fixtures from
the toolbar and from the keyboard, open them again, solve a bridge of each form, a wall on a path of
its own, a tunnel on a drawn path, lamps on a bridge and lamps on a short stretch of a road, draw a
solved bridge beside an earthwork and read what the Inspector says of it. They also solve each kind
from Studio's run widget. Copy style
surveys the built bents and a deck with a modded parapet, on two more worlds that
[`tests/studio_host_site.py`](../tests/studio_host_site.py) writes beside the first. It needs a
Studio that lets a tool with a pick be finished without its drawing, as the pinned one does.

```sh
./gradlew :studio:studioHostTest -PstudioCheckout=../assembly-studio
```

## How staleness flows

`ae solve --stale` solves each element that lacks a solved file or has a stale one, after the
elements it reads, and proposes the answers as one review set. A road, a structure that carries it
and an earthwork that lists the structure in `fits` are solved in that order. The files of one
solve are accepted or refused together.

`planTest` checks the two tables below with the [stand-in road](#the-stand-in-road), the
[test structure](#the-test-structure) and an earthwork, in
[`tests/fixture_staleness.py`](../tests/fixture_staleness.py). In them, the earthworks that fit a
structure are solved again after it.

### What a structure reads

| Input | Member | Declared read | What solves again |
| --- | --- | --- | --- |
| The carried element: its members and the bytes of its files, its kit and solved files included | `carries` | `Read.OfDigest` | The structure and the earthworks that fit it |
| The type | `type` | `Read.OfDigest` | The structure and the earthworks that fit it |
| Each element a bridge, a tunnel, a conduit or a culvert crosses: its members and the bytes of its files | `crosses` | `Read.OfDigest` | The structure and the earthworks that fit it |
| Each bridge beside a bridge: its members and the bytes of its files | `beside` | `Read.OfDigest` | The bridge and the earthworks that fit it |
| The water body a culvert serves: its members and the bytes of its files | `channel` | `Read.OfDigest` | The culvert and the earthworks that fit it |
| The type of a culvert's headwalls | `headwall` | `Read.OfDigest` | The culvert and the earthworks that fit it |
| The water body at the upper end of a lock or a weir: its members and the bytes of its files | `upper` | `Read.OfDigest` | The structure and the earthworks that fit it |
| The water body at its lower end | `lower` | `Read.OfDigest` | The structure and the earthworks that fit it |
| The bytes of the structure's kit | `kit` | none | The structure and the earthworks that fit it |
| The assembly's settings | | none | Every element |
| The assembly's bounds | | none | Every element. After a change of height the earthwork, the road and a bridge stop, since each keeps the old one with its saved ground |
| The protections | | none | Each element whose solver reads them: here the road, the structure and the earthwork |

A declared read orders the solves and lets the solver take a digest. The kit needs none, since the
file is the structure's own. The Engine records the settings, the bounds and the protections that a
solver read in its solved file itself. A test in `tests/structure` fails when a kind of structure
declares a read that this table does not list, or lacks one that it does.

### What else solves again

| Edit | What solves again |
| --- | --- |
| The structure's own members | The structure and the earthworks that fit it |
| An earthwork's own members | That earthwork |
| The road's members | The road, the structures that carry it and the earthworks that fit them |
| The bytes of the road's kit | The same, though the structure has another kit |
| The bytes of a kit that the road and the structure both name | The same |

An edit of the road reaches a structure whose own kit and type did not change, since the digest of
the carried element covers the road's files.

A release can change the [solved file](formats.md) itself. It is now of version 6 for a structure
with an [open waterway](#open-waterways) and of version 5 for one without, and a solved file of
version 4 or earlier is stale, so `ae solve --stale` solves each such element again, the
hosts of other extensions that write the format included.

### Accepting and building

Accepting a review set makes its solved files current, so a second `ae solve --stale` solves
nothing while nothing else changes. Building is another matter. The Engine holds a solved file to
the cells its solver read, so a solver that read cells the applied plan then changed is stale, and
the next `ae solve --stale` runs it again.

In the test world, building the plan makes all three stale, the structure too, since the check of its
finished cells reads the blocks where they go. All three can be solved again over what stands. The
earthwork reads what stood there before under
[blocks that the design built](https://github.com/AssemblyEngineers/assembly-earthworks/blob/main/docs/reference.md#build-on-an-earthworks-ground),
such as those of the road, which it does not fit. The Engine knows them from the receipt of the
applied plan.

Without that receipt the earthwork stops at them, saying that the survey found a built or unknown
block, and `ae solve --stale` proposes nothing. The road and the structure can still be solved and
accepted by name, as in `ae solve road --assembly bay --component roadfixture --solver formation`,
but `ae plan` stays refused while the earthwork is stale. Going back to the blocks from before the
build makes the first answers current again.

A road, a bridge and fixtures claim the cells they fill, so an earthwork that lists each of them
that stands in its areas in `fits` is solved again over them as built, and nothing needs rolling
back. A change of the bridge then gives back the
ground it leaves in the same plan, and the road, which keeps the ground it found, judges its
stations as before. The test structure claims no cell.

`planTest` imitates the build by writing the planned cells into the capture, and the rollback by
going back to the first capture.

### Reads a kind must not add

A declared read, of a digest, a feature or the cells of another element, has that element solved
and lowered first. Two elements that read each other have no order. So that the extension never
makes such a pair:

* A kind of structure declares its reads through `carries` and `type`, and a bridge through
  `crosses` and `beside` too. No kind adds one through any other member that can name an earthwork, or anything
  else that reads the structure. An earthwork reads what it lists in `fits`.
* A host declares no read of a structure that carries it, or of an earthwork that fits it.
* A structure type declares no read of the structures that use it.

A design that puts an earthwork in one of those two is still a loop, such as `carries = grade` on
a structure that `grade` fits. The run then stops before its first job, so it solves nothing else
either, with `AE3003` `cycle` at each of the two and `AE8029` `cycle`, which names both.

`crosses` reads what it names, so it must not name an earthwork that lists the bridge
in `fits`. A design that does is a loop of the same kind: `ae solve`, by name or with `--stale`,
reports `AE3003` `cycle` at both and `AE8029` `cycle` and runs neither, and `ae plan` reports the
two `AE3003`.

## The golden results of the built-in types

[`tests/type-goldens`](../tests/type-goldens/) holds one text file for each built-in type, on a
straight and on a curved line, with each shipped kit. A file gives what the solve said, the places
of the parts in slots, and every planned cell with its palette, drawn layer by layer from the bottom.
It holds no digest and no identity of the Engine, so it changes with what is built, with what
the solve says and with the rows of the independent check, which a bridge's file lists.
[`tests/type_cases.py`](../tests/type_cases.py) gives each type its line and its members, and the same
structures are the [gate case `types`](../tests/gate-cases/types/), whose `walk.txt` says where each
one stands.

`planTest` checks that the case's design and the files are current, and that every plan has no
finding. It plans one case twice, in two new worlds, and compares the whole plans byte for byte. It
then edits one member of a bridge, a wall and a tunnel type and one cell of a kit, and checks that
exactly the structures that read what was edited need a new solve. After a change that is meant to
show, write the files again and read the differences.

```sh
./gradlew writeTypeGoldens
```

A tool changes each number and word of the built-in types once, and drops each entry of their
lists, and prints the changes that no golden result notices. It solves every changed type with a
plan of its own, so it takes too long for `check`. Run it after `./gradlew fixtureSite` when a type
or its case changes.

```sh
python3 -E -B tests/type_mutations.py
```

## Offline checks

`check` runs these without a Minecraft server.

| Task | What it does | Needs the runtime |
| --- | --- | --- |
| `validateRuntimePin` | Checks that the pin is well formed and that the build compiles against the Earthworks it names | No |
| `fixtureTests` | Python tests for the runtime pin, world publication, solve acceptance, the gate harness, the proof terrain and the shipped kits | No |
| `:authoring:engineTest` | Lays types out over the lowering of the Engine runtime: closed linings, brace ends beside a carried deck, bends, the edge of the assembly and every built-in type with each shipped kit, and checks that the pictures of [the types](#the-pictures-of-the-types) and [the kits](#the-pictures-of-the-kits) are current | Yes |
| `fixtureSite` | Installs the components into a world under `build/fixture` with `ae component add --file` | Yes |
| `planTest` | Solves and plans the fixture kinds, checks that an earthwork solves after the road it fits, takes the test structures through their stale solves and stops, plans the shipped kits and solves every built-in bridge type with each, checks the library's types in new sites and as copies, holds [the golden results](#the-golden-results-of-the-built-in-types), and checks that the loader refuses a forbidden class | Yes |
| `proofTest` | Plans an empty design over the [ground of each proof case](../tests/proof/README.md), and over the real cuts that are there | Yes |

The loader holds every component to the extension API's bytecode allow-list as it is added, so
a forbidden class in this component's Engine part fails `fixtureSite` with the Engine's finding.

For what no published kind does, the world also holds six fixture
components: a [small one](../tests/post/) that requires it, the
[stand-in road](#the-stand-in-road), the [test structure](#the-test-structure), the
[test wall and tunnel](#the-test-wall-and-tunnel), and the two that use this component as
[another extension](#api-for-other-extensions) does, [a lane](#a-road-that-asks-for-its-bridge)
and [a pennant](#slots). `planTest` solves
a post, a road and a structure that carries the road with `ae solve --stale`, accepts the results
and plans them with no findings against a synthetic four-chunk world. It
compares the post's saved bytes and cells and the road's formation and deck with values written
by hand. Inside the square that holds the road's one curve, it checks the deck's height and shape
rather than each cell. It then edits the post, solves it by name with `ae solve` and plans again.
Last it edits the road into members no deck can be laid from, and checks that planning asks for a
solve and that the solve gives the reason.

`planTest` solves the designs of the [viaduct gate](#live-gates) on the ground of their proof cases
and measures what they build, in [`tests/fixture_viaduct.py`](../tests/fixture_viaduct.py) and as [the
proof cases](../tests/proof/README.md#solved-cases) say.

`planTest` puts a road, a bridge, a tunnel, a wall, lamps, a sewer and an earthwork on [one
world](../tests/proof/README.md#everything-on-one-site), solves them in one run and builds the plan.
In the built blocks it checks that the road is unbroken and clear, through the bore too, that the
space a formation asks to have cleared holds only its element's blocks and the road's, that every
lamp stands, that the earthwork's bank is behind the wall and that the sewer can be walked from one
shaft to the other under the road, in
[`tests/fixture_everything.py`](../tests/fixture_everything.py).

`planTest` builds the designs of the [gate of the walls](#live-gates) in the simulated world, in
[`tests/fixture_wall_gate.py`](../tests/fixture_wall_gate.py). It solves each in two worlds to the
same bytes, holds the water of the whole capture to the cells the case names, and solves each
element again with the walls standing, which gives the same answer. Only an earthwork solved after
its wall holds another digest of the wall. The record of the world that the Engine saves before an
answer is not the same as before the build, and neither is the ground the walls keep in their store.

`planTest` bores [tunnels](#tunnels) through ground of their own, in
[`tests/fixture_tunnels.py`](../tests/fixture_tunnels.py): straight, on a slant, curved, climbing and
climbing around a curve, each built, solved again, moved and moved back. It bores the ridge of the
proof cases for a path of its own and under a road, and checks each finished world by a walk of its
own. The cut of a real ridge is private, so it is only reported as skipped where it is not to be had.

`planTest` also plans [bridges](#bridges) over a gorge of its own, in
[`tests/fixture_bridge.py`](../tests/fixture_bridge.py): one of each of the three types on piers on its
own path, one of them in a river with seagrass, one that carries the stand-in road and sets no cell
of its deck, one that keeps its supports off a road it crosses, one with an earthwork at each end and
an open span between them, one whose changed `span` moves a pier off a kept box, and an arch and a
suspension bridge that each fell a tree in the way of a rib or a tower and then move away. Without
the bridge that carries it, the road's span over the gorge blocks the plan.

[`tests/fixture_walls.py`](../tests/fixture_walls.py) builds walls of the kind `wall`: the three types
on the steep cut of the proof cases, walls across a dip, through a pond and a tree, under a road and
with an earthwork behind them, and lines of four shapes that are moved and taken out. It judges what
the plans leave in the world by itself: every column that holds wall blocks is whole down to rock.

In [`tests/fixture_wall.py`](../tests/fixture_wall.py) `planTest` builds the test wall on a slope with
grass, a tree and a pond beside it, moves it and then moves it away from the slope. Every cell it
held is as it was before the wall, compared one by one.

[`tests/fixture_long_spans.py`](../tests/fixture_long_spans.py) plans `std_arch`, `std_truss`,
`std_suspension` and a copy of `std_arch` with its rib at another height over wide water, checks how
each stands and compares their blocks with [`tests/long-span-goldens`](../tests/long-span-goldens/),
which `./gradlew writeTypeGoldens` writes again too. It also solves a truss longer than its
`max_span` and expects the stop. Last it plans `std_arch` and `std_suspension`, much longer and 9
wide, on flat ground round a sweep, an S-curve and a turn back, on a diagonal and up a climb, and
expects every support to stand and no finding. A `std_suspension` that carries the stand-in road on
a slant is built, solved again with nothing left to plan, moved along the road and taken away.

[`tests/fixture_guides.py`](../tests/fixture_guides.py) plans four types whose guides go through
[points](types.md#points): an S-curved guide, a stepped one, a pointed arch and one that swings
outward with a pier under its middle, each on a straight and a curved line. It compares their blocks with
[`tests/guide-goldens`](../tests/guide-goldens/), which `./gradlew writeTypeGoldens` writes again too.

[`tests/fixture_unplanned.py`](../tests/fixture_unplanned.py) plans the five structures of
[`fixture/unplanned`](../fixture/unplanned/), which [`docs/types.md`](types.md#writing-your-own)
shows as examples of writing your own: a covered bridge, a walk with flying buttresses, a
cable-stayed fan, a floating bridge and a broken one. It solves them on the ground of the proof case
`unplanned-structures`, plans them together and measures in the planned blocks what makes each what
it is. It also solves a rampart and a broken bridge 9 wide and covered bridges at 45 degrees and at 3 to 1.
`fixtureTests` holds the types and the bridge that the page quotes to those files.

The world also has the library's types and [three more](../fixture/bay/types.ae), which together use
every form that the contract names, and planning reports nothing about them. In a copy, `planTest`
misspells the name of a guide and that of a support, and gives one name to two guides. It expects
the Engine's findings for each. A role that no kit has gets none, since only a structure's solver
reads the kit.

In a copy of its own, one `ae solve --stale` solves the post, the road and the test structures,
the road before the two that carry it, and the plan has no findings. `planTest` checks the
structures' cells, then moves the road's line and solves what that made stale, edits a kit that
two of them name, edits a file that none names and installs a test component whose default kit
differs in one cell. Each time it checks which elements need a solve. It also removes the default kit's library
from `world.lock`, stops the test structure's solver from edited designs and plans a climb on a slant,
which puts two cells in some columns. It takes a role that the type needs out of a kit, writes a
block that the registry lacks into one, then one whose sides no block pack describes, and gives a
structure a wider `section`.

`fixtureTests` holds both [shipped kits](#the-shipped-kits) to every name the built-in types use,
reading the names from [the built-in types](../library/), and to rules about their shapes: which roles
are whole blocks, which way the parts of a brace point, and where each section leaves its clear space
and its line. `planTest` checks that no kit uses a block that Earthworks takes for ground, reading
its tables from the installed component, and that `ae fmt` leaves each kit as it is. It plans a test
structure that names each in turn, lays every section and part out as `cells` elements, so that the
plan works out how their walls, panes and fences connect, and plans the lamps and bollards among
slabs, stairs and whole blocks built by hand and on each parapet. It plans a stone wall beside a slab
and a stair built by hand, and expects a finding for a chain or a lantern on a wall and for a stair
beside one that the plan would turn or whose corner its neighbors do not make. The fixture world's
registry lists few blocks, so these plans add the 1.20.1 entries in
[`tests/shipped_kits_registry.json`](../tests/shipped_kits_registry.json). A block added to a kit needs
its entry there.

Last, `planTest` solves each of the seven built-in bridge types with each kit on a straight, a slanted
and a curved line, through the test structure. Of those solves it plans one, `std_suspension` with
plain stone on the slanted line, and expects no finding. The wall and tunnel types are laid out with
the kits by `:authoring:engineTest`, and planned for
[the golden results](#the-golden-results-of-the-built-in-types).

`planTest` also adds the component to a world with no design of its own. The locked library has the
bytes of [`library/`](../library/), planning it reports nothing, `ae fmt` leaves its files as they are,
and an element of the assembly with the name of a type is `AE2005`. A new bridge that names
`std_bents` solves. A copy of `std_arch` gives the cells of the original, and changing the copy's
rise leaves the structures that use `std_arch` current. `ae check` verifies only the receipt of an
apply, so planning is what checks the library.

[`tests/fixture_ends.py`](../tests/fixture_ends.py) builds a bridge
[given by positions](#ends-given-as-positions) under a road, with fixtures at its slot, then adds 20
blocks to the start of the road, shortens it and gives it a bend, and expects the same cells each
time. It moves the road too far, grows the road before a bridge that is built, and shortens the road
before a tunnel. It also changes the road under a bridge and lamps that have the members the Bridge
and Fixtures tools write.

In other copies, [`tests/fixture_carried.py`](../tests/fixture_carried.py) holds the road and the
structures to [what a carried kind declares](#what-a-carried-kind-declares). It deletes a bridge and
restores it, shortens one, points one at another road, declares two on one road, carries the road
with a wall and with a tunnel, and solves the road again over a standing bridge.

Another copy holds the road, one structure that carries it and an earthwork that fits the
structure. `planTest` takes them through [how staleness flows](#how-staleness-flows) and a design
with a cycle.

In another copy of the world it adds an earthwork that lists the road in `fits`, and checks that
`ae solve --stale` solves the road first and then the earthwork. It does not accept or plan the
earthwork. It also installs a second build of the fixture component that reads a clock, and
expects the refusal. The offline checks do not run `ae check`, which verifies the receipt of an
apply to a live world.

`build/fixture` is replaced only after a whole installation succeeds. Copy it before editing
it, since the next build overwrites it.

## The pictures of the types

[`type_pictures.txt`](../studio/src/main/resources/urban_infrastructure/studio/type_pictures.txt) holds
a picture of each built-in type for Studio's picker, as the strokes of a
`Contributions.Picture`. Each is drawn from the cells that the type's solve gives with the plain stone
kit along a straight line over level ground. The ground, the water, the passage through `std_headwall`
and the ground over the two tunnels are drawn around them and come from no solve. The Studio module
does not load these.

Where a bridge's `type` is picked, Studio shows each bridge type of the assembly and of the locked
libraries as a tile. The module draws the tile when the design changes, for a type of your own as
for a built-in one: its side over level ground, from the type's supports, guides, sections and
braces. It is a sketch and not a solve. Supports too far apart for the picture to hold one are
drawn as two, and a leg that hangs further than the picture reaches is cut at its edge. A type with
nothing to draw shows its name alone.

After a change to a built-in type, the plain stone kit or the layout, write them again and look at
them.

```sh
./gradlew writeTypePictures
```

The task needs the [pinned Engine runtime](#provision-the-engine-runtime).

## The pictures of the kits

[`docs/kits.md`](kits.md) shows one bay of each section of each shipped kit, the four blocks of
each brace and each part, with the pictures under [`docs/kits`](kits/). The page and the
pictures are written from the kit files, names, sizes and comments included, in flat colors of our
own and with no texture of the game.

After a change to a kit, write them again and look at them. The task needs the
[pinned Engine runtime](#provision-the-engine-runtime), and a block new to a kit needs a color and a
shape in `BlockLooks` first.

```sh
./gradlew writeKitPictures
```

## What CI runs

Every push runs the [Verify workflow](../.github/workflows/verify.yml), which calls the
organization's shared [Java workflow](https://github.com/AssemblyEngineers/.github/blob/main/.github/workflows/java-ci.yml)
at a pinned commit. It assembles the component from the published packages alone, builds and
installs the pinned Engine runtime, runs `spotlessCheck` and `javaQuality`, checks that
Checkstyle covered every tracked `.java` file, then runs `./gradlew build fixtureSite`.
Earthworks comes from its published package at the pinned version. The only credential is the
job's own token.

The plan checks take the longest and run in seven parts, each on its own machine. When main moves to
a commit whose parts all passed in an earlier run, they are left out there, and the summary of the
run links to the earlier one. A run started by hand checks everything.

CI opens no Studio window and connects to no Minecraft server. Finding the packaged module in a
Studio host, taking screenshots and
[applying a plan in a live sandbox](#live-gates) are run by hand.

## Live gates

A live gate applies a plan to a real server, compares the world cell for cell and rolls it back.
Gates are run by hand. They are not part of `check` or `build`, and CI does not run them.

A gate needs Docker on this machine, Git, the [pinned Engine runtime](#provision-the-engine-runtime)
and an Engine repository that holds the pinned revision. Name a case. The run first builds the
fixture world from the checkout with `./gradlew fixtureSite`, so it needs what that task needs.

```sh
python3 -E -B tests/gate.py run post
```

| Case | What it does | Expected |
| --- | --- | --- |
| `post` | Applies the fixture component's two posts and rolls them back | Passes with an empty water diff |
| `pad-post` | Applies an earthwork and the posts that stand in its fill, and rolls them back | Passes with an empty water diff |
| `capped-walls` | Applies walls under fences, panes and iron bars, with some beside or below blocks that only the world holds, and rolls them back | Passes with an empty water diff |
| `bank-leak` | Clears one cell of a bank that holds water | Passes when water runs out, `ae check` answers `differs` and the rollback closes the bank again |
| `types` | Applies the 60 structures of [the golden results](#the-golden-results-of-the-built-in-types), side by side on flat ground, and rolls them back | Passes with an empty water diff |
| `piers-in-water` | Applies two bridges whose piers of walls stand on full footings, one in a pool over bare rock and one over a bed soft with sand, beside a trunk in the water, and rolls them back | Passes when the footings' cells alone lose their water, only the named walls and trunk cells come to hold it, no water moves and the rollback gives back every cell |
| `dammed-valley` | Applies a dam across a valley and the lake behind it, over a pool that the dam takes, and rolls them back | Passes when the pool's cells alone lose their water, only the lake's cells come to hold it, no water moves and the rollback gives back every cell |
| `culvert-through` | Applies a road on an embankment across a stream and the culvert that lets the stream through it, waits 1200 ticks and rolls them back | Passes with an empty water diff, so the embankment dams nothing |
| `lock` | Applies a lock and the two channels it stands between, waits 12000 ticks and rolls them back | Passes when only the channels and the chamber come to hold water, no water moves and the rollback gives back every cell |
| `open-lock` | The same lock with `gates = none` and nothing bound, so the upper water runs into the chamber | Passes when water runs, none of it changes outside the lock between its walls and the rollback gives back every planned cell |
| `portal-bents` | Applies a viaduct on portal bents over the road and river of a valley, and rolls it back | Passes with an empty water diff |
| `road-below` | Applies a viaduct that leaves out the bent that would stand in a wide road, and rolls it back | Passes with an empty water diff |
| `low-soffit`, `low-soffit-setting` | Applies a low viaduct over a road that the line one block higher, or an assembly that asks for 3 clear blocks, lets through, and rolls it back | Passes with an empty water diff |
| `deleted-bridge` | Applies a road on a bridge, takes the bridge out of the design, plans and tries to apply, and rolls back | Passes when the plan without the bridge is blocked with `AE5009` for the bridge's standing blocks and the one error for the road's uncarried span, `ae apply` refuses it, no cell changes and the water diff is empty |
| `through-arch` | Applies an arch of the type `std_arch` from bank to bank of a strait 108 blocks wide, and rolls it back | Passes with an empty water diff |
| `truss` | Applies a bridge of the type `std_truss` over a channel 60 wide, and rolls it back | Passes with an empty water diff |
| `suspension` | Applies a bridge of the type `std_suspension` over the strait, with its two towers in the water, and rolls it back | Passes when the cells of the towers' legs and footings alone lose their water, no water moves and the rollback gives back every cell |
| `climbing-curve` | Applies a bridge that climbs 1 in 6 around a curve, with lamps on its parapets, and rolls it back | Passes with an empty water diff |
| `moved-bridge` | Applies the viaduct of `portal-bents`, moves it 12 blocks along the road, plans before and after solving it again, applies that too, and rolls both back | Passes when the first plan after the move is blocked as stale, the world is as if the moved design had been built from the start, one more plan writes nothing and the rollback gives back every cell |
| `moved-lamps` | Applies a bridge with lamps, moves it two blocks to the side, so that the arms of the old and the new lamps meet, applies that too, and rolls both back | Passes as `moved-bridge` does |
| `built-since-solving` | Solves the same viaduct with a capture that lacks a house, in a world where the house stands, and tries to apply the plan | Passes when a plan from the capture with the house is blocked as stale, the world refuses the other one, and no cell changes |
| `street-lamps` | Applies every part of both shipped kits: lamps on the median and the edges of a street and in a plaza, bollards, and fence posts with a rail. The fixture kit adds pylons with a wire. Rolls it back | Passes with an empty water diff |
| `ridge-tunnel` | Applies a tunnel bored through a ridge past its cave, with a portal and an earthwork at each face and a protection around it, and one covered over beyond the ridge. Rolls them back | Passes with an empty water diff |
| `lamps-taken-out` | Applies the bridge and lamps of `climbing-curve`, takes the bridge out with `remove = yes`, applies that too, and rolls both back | Passes when every cell is as at the start after the take-out and one more plan writes nothing |
| `piers-taken-out` | Does the same with a bridge whose footings take the place of a pool's water | Passes as above, with the pool's water back |
| `aged-city` | Applies a road, a bridge, lamps, a wall, a tunnel, a conduit, a culvert, a closed lock and their earthwork in one world between trees, saplings and snow. The game changes it for as many random ticks as in six hours and forty minutes. Then the lamps move, the bridge, the tunnel, the culvert and the conduit are taken out, and everything is rolled back | Passes when grass under something built has turned to dirt, nothing built has changed, the next two plans write nothing, each change settles, the world is then as a plan of the changed designs over the overgrown ground makes it, and the rollback gives back that ground |
| `hollow-wall` | Applies a wall along the front of a cut, over a pocket of soil that does not bear it, with returns that close the hollow behind it, and rolls it back | Passes with an empty water diff |
| `wall-and-earthwork` | Applies a wall in front of a steep cut and the earthwork that brings the ground behind it up to its top, and rolls them back | Passes with an empty water diff |
| `wall-and-fill` | Applies a wall on flat ground and the earthwork that makes the ground behind it, held at its top and sloping down to the field, and rolls them back | Passes with an empty water diff |
| `quay-and-dam` | Applies a quay along a lake and a dam in place of the earth bank of a reservoir, and rolls them back | Passes when the water under the back of the dam alone goes, no other cell gains or loses water, no water moves and the rollback gives back every cell |
| `wall-types` | Applies the five built-in wall types, each as a straight wall in plain stone and a slanted or bent one in modern concrete, on ground that gives each its job, with an earthwork behind each retaining wall, and rolls them back. `walk.txt` beside [the design](../tests/gate-cases/wall-types/) says where each stands and what to look at | Passes with an empty water diff |
| `weir` | Applies a weir and the two channels it stands between, waits 12000 ticks and rolls them back | Passes when water runs, none of it changes outside the walled drop and the rollback gives back every planned cell |
| `canal` | Applies a canal that goes down a hill through a lock and then a weir, with the earthwork that digs its three channels, waits 12000 ticks and rolls them back | Passes when water runs, none of it changes outside the walled drop of the weir and the rollback gives back every cell |
| `spillway` | Applies a dam with a weir in it, the lake behind it and the pool below, waits 12000 ticks and rolls them back | Passes when water runs, none of it changes outside the dam's opening and the walled face, and the rollback gives back every planned cell |

The cases from `portal-bents` to `deleted-bridge` are the gate of the viaduct. Each stands on the
ground of a [proof case](../tests/proof/README.md#solved-cases), and `planTest` measures what their
plans build. `through-arch`, `truss`, `suspension` and `piers-in-water` are the gate of the long
spans, and `planTest` measures the first three too: the arch's ribs, the web of the truss, the
hangers and beams of each, and that both sides are alike. `climbing-curve`, `moved-lamps` and
`street-lamps` belong to the gate of the fixtures. `ridge-tunnel` is the gate of the tunnels.
`planTest` holds the steps of the deck of `climbing-curve` and the place of every lamp on the same
line. The cases from `hollow-wall` to `wall-types` are the gate of the walls, and `planTest`
measures what each builds.

`studio` is no case. It has Studio drive the gate with the pointer alone, and needs the built
checkout that [testing the Studio module](#testing-the-studio-module) needs:

```sh
python3 -E -B tests/gate.py studio --studio-checkout ../assembly-studio
```

The sandbox starts on the ground of `everything-together` with its road alone. `WholeSiteApplyTest`
places, solves and plans the whole assembly there, applies it and rolls it back, and does both once
more with the records of the first round in place. The harness compares the world from outside:
after the first apply it holds the planned cells and no other change, and after the last rollback it
is as at the start. As in the cases, a block beside a planned cell that
only changed how it connects isn't counted, and the result lists it as `connection_updates`.

The assembly has a weir with its upper and lower channel, so water runs on after the apply. Over the
weir's crest and along the lower channel a cell that is to be air may hold running water. Planned
water has to stand as planned. The result lists the cells with running water as `running_water`, and
the run fails if there are none. Studio's log is `studio.log` in the run's directory.
`studioHostTest` skips the test, since it has no sandbox.

`bank-leak` is the harness's own control. It shows that the diff catches a leak and that fluid
ticks run with no player online, so run it after changing the harness. `ae check` has to answer
`differs`, since water then stands in the cell the plan cleared. The Engine rolls back a cell that
it cleared while water runs in it, so the bank is closed again and the water drains. The case fails
if the water or the `differs` is missing, if the rollback is refused, or if any cell is left
different after it. The sandbox is removed afterwards either way.

The first run clones the pinned Engine revision under `build/gate` and builds its sync mod there.
The clone comes from the `assembly-engine` directory beside this repository's main checkout;
`--engine-source` names another path or a URL. Unless it is a path that exists, it must not hold
`@` or `?`, so that no user, password or token reaches a log. Name an SSH user in the SSH
configuration, under a host alias.

Each run goes through these steps:

1. Build the fixture world, and start a new server whose world is written from the case's capture.
   Check that the server loaded exactly those cells.
2. Turn off random ticks, mob griefing, weather, fire and spawning, and forceload the capture's
   chunks. Fluid ticks stay on.
3. Capture, then solve and accept whatever has no current solution, and plan.
4. Refuse a plan with a cell outside the case's box, or with an element of its designs that holds
   no planned cell and that the case doesn't name in `writes_nothing`.
5. Apply, wait the case's time in game ticks and capture again.
6. For a case with a `deletes`, take that design file and the solved files of its elements out of
   the assembly, solve and plan again, try to apply the plan and capture. The plan has to be blocked
   with the findings the case names, the apply refused and every cell as after step 5. A finding
   that only says that an element has nothing to write does not count. The design and every
   solution file are then as they were.
7. For a case with a `moves_to`, put that design in place of the first and plan, which has to be
   refused as stale. Then solve, plan, apply, wait and capture again. The same designs are planned
   once more in an empty world over the ground from before the first apply. That plan has to hold
   every element as in step 4, and the world has to be as it says. Cells that the case names in
   `stands_after_move` are compared with what the case says.
8. For a case with an `ages`, log a stand-in player in, turn random ticks up and wait, since the
   game ticks blocks at random only near a player who is not a spectator. Turn them off, check the
   receipt again and plan twice. Then solve, plan and apply each of the case's later designs, and
   compare the world with a plan of them in an empty world over the first ground and what grew on
   it.
9. Roll back, let water settle, capture again and compare with the start, and with what grew
   since for a case with an `ages`.

`--wait-ticks 12000` waits ten minutes of game time. It must be at least 60, because lava takes 30
ticks for a step. `--timeout` bounds the whole run in seconds. A run that fails, is interrupted or
times out still attempts the rollback, writes its result and removes its containers, unless
`--leave-up` asked for them to stay.

The server runs without accounts, since the stand-in player has none. Its ports are open on this
machine alone.

### What a gate owns

The sandbox is the compose project `urban-infrastructure-gate`, with containers, a volume and a
network whose names start the same way, published on 127.0.0.1 ports 25590 and 28790
(`--game-port`, `--sync-port`). A run refuses to start when one of those names exists without the
label `org.assemblyengine.urban-infrastructure-gate`, when a sandbox is still running or when a
port is taken. Keys are made for each sandbox, kept in `build/gate/sandbox` in files only their
owner can read, and removed with it. One gate command runs at a time on a machine, from whichever
checkout.

### Evidence and walking the result

Each run writes `build/gate/runs/<time>-<case>-<id>/result.json` beside its captures, its world
with the plan and receipts, and the server's log. No run replaces another's directory. `build` is
not under version control, so copy what an issue links to before it is cleaned.

Captures are compared whole, not only inside the case's box. The result lists:

- `water.planned`: the water and lava cells the plan wrote.
- `water.unplanned`: the water and lava cells that changed without the plan.
- `water.unmoved`: the water in waterlogged blocks and water plants the plan wrote that still has a
  side it should flow out of.
- `water.displaced` and `water.gained`: for a case that names the water it replaces, the cells
  that held water or lava before the apply and hold none after it, and those that hold it only
  after.
- `other_changes`: every other block that changed without the plan.
- `connection_updates`: blocks beside a planned cell that only changed how they connect, such as a
  fence, wall, pane or stair shape.

A case passes only when `water.unplanned`, `water.unmoved` and `other_changes` are empty, apart
from the cells the case allows. `findings` holds everything a run saw against the case, and
`failures` what of that fails it.

The game schedules no tick for a waterlogged block a plan writes, so it lets no water out until a
neighbor changes, and waiting longer does not help. The gate therefore judges `water.unmoved` from
the capture: each side of the cell and the one below, against what lies there. Only the full faces
of slabs and stairs hold water in. Every other waterlogged block counts as open on all sides, which
fails some blocks that would in fact keep their water. A neighbor keeps the water out when it
already holds water, can be waterlogged, or has a full face toward the cell in the registry. Snow
has no such face here, because water washes it away. A dry block that can be waterlogged and has no
full face there still counts as open when two or more of its own four horizontal sides hold water,
since the game can form a source in it.

A water or lava block queues its own tick when it is placed, so it is not judged this way. An open
side of one shows as unplanned fluid after the wait.

`--leave-up` keeps the server running and applies the plan again after the rollback has been
checked. The result's `walk` entry has the address and the camera spots. Join with a Minecraft
1.20.1 client, which starts as a spectator, and give yourself operator to use the `tp` commands:

```sh
docker exec urban-infrastructure-gate rcon-cli op <your name>
python3 -E -B tests/gate.py down
```

`down` removes the sandbox, and its key files from the checkout that made it, which may be another
one.

### Add a case

A case is a `Case` in [`tests/gate_cases.py`](../tests/gate_cases.py): its design files, the capture
the world starts from, the box the plan must stay inside, whether the plan may write water or lava,
the wait in ticks (60 or more) and the camera spots. It can also name `allowed_changes`, the cells
whose blocks may change without the plan, each with a reason. After the rollback that covers only a
cell the plan does not write and that holds and held no water or lava. A case can also name
`writes_nothing`, the elements that are meant to hold no planned cell, `deletes`, a design that
the run takes out after the apply with the findings the next plan has to give, `ages`, which leaves
the finished work to the game before later designs change it, and `expect=LEAK` for a control.
`water_displaced` lists the cells that must lose their water and `water_filled` those that must come
to hold it, and then no other cell may lose or gain any. `captured(path)` starts from a snapshot
that `ae fetch snapshot` stored. The box must lie at least one chunk inside the capture. The save
writer places blocks and biomes of the overworld, and refuses a capture that holds a block entity. A
capture holds no pending fluid ticks, so water caught while it was flowing stays still until
something beside it changes.

## Demo world

The demo world is a server for a person to walk, with one plot for each thing worth seeing. It is
no test: the live gates above are. It uses their code under names of its own, so `gate.py down`
leaves it alone and it leaves the gates' sandbox alone. It is always built by `ae plan` and
`ae apply`.

```sh
python3 -B demo/server.py up
```

This needs Docker and the pinned runtime, as a live gate does. It clones the Engine
from `assembly-engine` beside this repository, or from what `--engine-source` names. It builds the
components and the world, and opens the server at `127.0.0.1:25600`, for a plain 1.20.1 client. To build it again, run
`down` first, which removes the server and its world.

A player who joins gets the list of stops in the chat. A click goes to a stop and faces what is to be
seen, asks a question about it and takes the answer. The bar at the top names the plot the player is
in, with its kit, its issue and the commit the world was built from, so a screenshot says what it
shows. A stop that nobody has answered for yet is marked as new.

Stops 14 to 19 are the parts of one world with every kind of structure, `tests/proof/everything`, on
the ground of the proof case `everything-together`. `demo/everything.py` reads both when the world is
built and moves them past the other plots, so the demo follows a change to either. A key that it does
not know stops the build, because it may hold a coordinate. Opening a view of the night stop sets the
time to midnight, and joining or opening any other view sets it to noon. The time is the same for
every player.

Stop 20 is two roads on a slant, each with a bridge over a valley and a tunnel into a hill that
starts at the station after the bridge ends, as
[structures that meet on one road](#structures-that-meet-on-one-road) describes.

What players answer and type is kept in `~/.local/state/urban-infrastructure-demo/record`, with the
stop, the position and the commit. `down` does not remove it.

- `python3 -B demo/server.py notes` prints it.
- `python3 -B demo/server.py where <screenshot>` finds the place a screenshot was taken from, by the
  time in its file name.

To add a stop, put its design in `demo/designs`, its ground in `demo/land.py` and its plot, question
and views at the end of `STOPS` in `demo/tour.py`. The record knows a stop by its number, so new ones
go last.

## Environment variables

| Variable | Read by | Meaning |
| --- | --- | --- |
| `AE_RUNTIME` | `engineTest`, `fixtureSite`, `planTest`, `proofTest`, the live gate | Absolute path of the Engine installation to use instead of the pinned `path`. It must be the pinned revision |
| `AE_PLAN_MAX_HEAP` | The runtime's `ae plan`, in `planTest`, `proofTest` and the live gate | Java heap limit for planning, such as `4g`. When it is unset the launcher uses `6g`, and `proofTest` and the live gate pass `2g` |
| `AE_REAL_TERRAIN_CACHE` | `planTest`, `proofTest` | Folder of the [real cuts](../tests/proof/README.md#real-cuts), as `-PrealTerrainCache` gives it |
| `AE_REAL_TERRAIN` | `planTest`, `proofTest` | `absent` skips the real cuts, as `-PrealTerrain=absent` does |
| `AE_STUDIO_RUNTIMES` | The Studio installer, when provisioning | Directory to install runtimes in, as `-PengineRuntimes` gives it. When it is set, set `AE_RUNTIME` too |
| `AE_URBAN_INFRASTRUCTURE_FIXTURE` | Studio's tests, and the [host tests here](#testing-the-studio-module) | Directory of a built fixture world of this repository. The host tests here set it to `build/fixture` |
| `ORG_GRADLE_PROJECT_githubPackagesUsername` | Gradle | GitHub username for the package repositories, instead of the user property |
| `ORG_GRADLE_PROJECT_githubPackagesPassword` | Gradle | Token with read access to the packages, instead of the user property |

## Install into a world

Urban Infrastructure requires Earthworks, which requires the `vanilla_1_20_1` physics pack.
The command below uses shell variables that the build does not read. Set `ENGINE` to an Engine
installation that accepts extension API 0.5.28 and authoring API 0.2.19, `AE_VANILLA_PACK` to the
pack's jar (the pinned runtime has it at `packs/vanilla-1.20.1/vanilla-1.20.1.jar`), and
`EARTHWORKS_JAR` and `URBAN_INFRASTRUCTURE_JAR` to the absolute paths of the two component jars.
Run this from the world's folder.

```sh
"$ENGINE/ae" component add --file "$AE_VANILLA_PACK" --file "$EARTHWORKS_JAR" \
  --file "$URBAN_INFRASTRUCTURE_JAR"
```

Add `"urban_infrastructure"` to `uses` in `world.ae`. The next `ae plan --assembly <name>` loads the
component.

## Open with the sibling repositories

The folder that holds the Assembly checkouts can have a `settings.gradle.kts` that opens them
as one composite build. That file is not under version control, so add this line to it by
hand.

```kotlin
includeBuild("assembly-urban-infrastructure")
```
