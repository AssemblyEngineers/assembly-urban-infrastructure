# Write your own type

A type says what a structure is made like: where its supports stand, which lines run along it and
which pieces join them. A kit says which block each of those is. Your bridge names a type with
`type =` and can name a kit with `kit =`. The same type with another kit is the same shape in other
blocks.

To `ae`, a type is one more block in a design file, like your bridge. `ae` reads every `.ae` file in
the assembly's folder, so you can keep types in a file of their own. The built-in types are blocks
of the same language, in files that `ae component add` copied into the world. A type you write goes
through the same solve and the same checks as they do.

This page starts from the `river_crossing` world of
[your first bridge](reference.md#your-first-bridge), with its `bay/bridge.ae` and the `SNAPSHOT` and
`REGISTRY` you fetched. After each change, solve, accept in Studio and plan, as you did there:

```sh
ae solve --assembly bay --stale --snapshot $SNAPSHOT --registry $REGISTRY
# accept in Studio
ae plan --assembly bay --snapshot $SNAPSHOT --registry $REGISTRY
```

The examples are bridges. Walls, tunnels, locks, culverts and weirs have types too, and you copy them
the same way.

## Copy a type

The built-in bridge types are in one file:

```sh
cat .ae-world/libraries/*/bridges.ae
```

If that finds more than one folder, take the one named after the digest that `world.lock` lists under
`libraries`. Find `bridge_type std_piers` in the file. Copy the block into a new file `types.ae` in
the `bay` folder, and give it a name of your own:

```text
bridge_type wide_piers {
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
```

A name can be used once in an assembly, so a copy still called `std_piers` stops with `AE2005
duplicate_name`. In `bridge.ae`, change `type = std_arch` to `type = wide_piers`.

This type has a `guide`, a line along the bridge: `edge` runs along both edges of the deck. It has a
`support` that repeats every 8 stations (a station is one block along the line) and goes down to rock.
The `slot` is a row of places on top of the edge where lamps can stand.

Over the river of the practice valley, which is 16 blocks wide, this solve stops with `AE8026`.
[The reason](#when-a-solve-stops) is:

```text
The bridge river_bridge has no layout: at station 25, a support would stand in water, and in_water is not yes. Set in_water = yes, or give a type or path that needs no support there.
```

A pier every 8 blocks can't keep out of a river that wide, and `std_piers` itself stops there
too. It is the type of a bridge that names none. Go on to the next section, which puts the piers
further apart. Over a dry valley, the copy solves as it is.

## Change it

Put the piers twice as far apart, and give the bridge a handrail on posts. Replace the block in
`types.ae`:

```text
bridge_type wide_piers {
  guides = [
    { name = edge side = both },
    { name = handrail side = both up = 3 part = beam }
  ]
  supports = [
    { part = pier every = 16 footing = footing }
  ]
  braces = [
    { brace = post from = edge to = handrail every = 4 }
  ]
}
```

`handrail` is a second guide, 3 blocks above the deck, and `part = beam` builds it in the kit's beam
block. A `brace` is a straight run of blocks from one guide to another, here a post every 4 stations.

This one solves, and two piers moved to keep out of the river. `ae` prints only where it put the
proposal. What the solver did stands there, and Review in Studio shows it too:

```sh
grep -o '"summary":"[^"]*"' .ae-world/jobs/<job>/result.json
```

```text
"summary":"3 spans, the longest 18 stations. The support wanted at station 18 stands at station 16: a support would stand in water, and in_water is not yes. ...
```

`ae` moves a pier a few blocks to keep it out of the river. Set `in_water = yes` on the bridge if it
may stand there.

A change to a type makes every structure that uses it out of date. If you plan without solving again,
you get `AE3005 stale` and `Planning is waiting for a solve`.

## Write one from nothing

This one is a tied arch: a deck on a pier at each end, with an arch over each side. Start with the
least a bridge needs, a line to follow and something to stand on. Add this to `types.ae` and set
`type = my_bowstring` in `bridge.ae`:

```text
bridge_type my_bowstring {
  guides = [
    { name = girder side = both across = 1 part = beam }
  ]
  supports = [
    { part = pier at = 0 side = both footing = footing },
    { part = pier at = 1 side = both footing = footing }
  ]
}
```

`at = 0` is the start of the bridge and `at = 1` is the end. `across = 1` is one column outside the
deck. Solve and plan it, and you have a flat deck with a girder along each side.

Now add the arch, as a second guide after `girder` (put a comma between them):

```text
    { name = arch side = both across = 1 up = 1 share_middle = 1/5 deep = 2 part = rib }
```

`up = 1` starts it one block over the deck at the ends. `share_middle = 1/5` raises the middle by a
fifth of the bridge's length, so a longer bridge gets a taller arch.

Nothing holds the deck up from the arch yet. Hang it with `braces`, and tie the two arches to each
other overhead:

```text
bridge_type my_bowstring {
  guides = [
    { name = girder side = both across = 1 part = beam },
    { name = arch side = both across = 1 up = 1 share_middle = 1/5 deep = 2 part = rib }
  ]
  supports = [
    { part = pier at = 0 side = both footing = footing },
    { part = pier at = 1 side = both footing = footing }
  ]
  braces = [
    { brace = hanger from = arch to = girder every = 4 },
    { brace = crossbeam joint = crossbeam_joint from = arch to = arch to_side = opposite every = 8 clear_over_deck = 4 }
  ]
}
```

`clear_over_deck = 4` leaves out a crossbeam that would be less than 4 blocks over the road. A
`joint` fills the steps where a brace runs at a slant.

`part` and `brace` name entries of the kit. A bridge without `kit =` uses `plain_stone`, which has
`pier`, `beam`, `rib`, `hanger` and the rest used here.

## Three structures nobody planned for

The repository holds types written for structures the library does not have. Each file in
[`fixture/unplanned`](../fixture/unplanned/) has a type and, at its end, one bridge that uses it on
other ground. To use a type, save the file into your `bay` folder as `types.ae`, in place of yours,
and delete the `bridge` block at its end.

A covered bridge with rafters, from [`covered.ae`](../fixture/unplanned/covered.ae). Its boards and
roof are blocks no shipped kit has, so it brings a kit. Save
[`timber.aekit`](../fixture/unplanned/data/kits/timber.aekit) as `bay/data/kits/timber.aekit` in your
world, and make the bridge:

```text
bridge river_bridge {
  path = [[6, -40, 16], [57, -40, 16]]
  width = 7
  type = covered_rafters
  kit = "kits/timber.aekit"
}
```

Keep the `earthwork banks` block under it. The roof is drawn for a deck 7 wide.

A cable-stayed fan, from [`fan.ae`](../fixture/unplanned/fan.ae). One tall pylon stands a third of
the way along, and cables fan out from it:

```text
bridge river_bridge {
  path = [[6, -40, 16], [57, -40, 16]]
  width = 7
  type = stayed_fan
}
```

Again keep the earthwork. The summary says that the pylon moved out of the water.

A walled walk on flying buttresses, from [`buttress.ae`](../fixture/unplanned/buttress.ae). Its wall
goes down to the ground along the whole line, so it wants dry land. Replace all of `bridge.ae` with
a walk along the west bank, 10 blocks over the ground:

```text
bridge bank_walk {
  path = [[6, -30, 29], [6, -30, 2]]
  width = 5
  type = buttressed_walk
}
```

If you have already applied `river_bridge`, [take it out](reference.md#take-it-out) first.

[Writing your own](types.md#writing-your-own) explains what each of the three does, and two more: a
bridge that floats and a broken one.

## When a solve stops

`ae solve` prints `AE8026` and no reason. The reason is in the JSON, with a `box` that says where:

```sh
ae --json solve --stale --snapshot $SNAPSHOT --registry $REGISTRY | grep -o '"stops":.*'
```

A reason names the problem, such as a role your kit does not have or a support that would stand in
water. Here is what the covered bridge says without its kit:

```text
"reason":"The type covered_rafters cannot be laid out: record 1 of guides: the kit plain_stone (urban_infrastructure:kits/plain_stone.aekit) has no role boards."
```

[Structure types](types.md) lists every field: [supports](types.md#supports),
[guides](types.md#guides), [braces](types.md#braces), drawn [sections](types.md#sections) and
[slots](types.md#slots).
