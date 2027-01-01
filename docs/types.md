# Structure types

A structure type says what a bridge, a wall, a tunnel, a [conduit](#conduit-types), a lock, a
culvert or a weir is made like. It is an ordinary element of one of six kinds, `bridge_type`,
`wall_type`, `tunnel_type`, `lock_type`, `culvert_type` and `weir_type`. A conduit takes a
`tunnel_type`. Each kind is data-only: a type sets no cells of its own. A structure names one in its `type` member, and a change to the type makes
the structure's saved solution stale.

A type holds the shape and a kit holds the look. A type says that a rib rises 14 blocks and that a
hanger stands every 6. The kit says which blocks a rib and a hanger are.

This page is the contract. A solver reads a type through it, the
[built-in types](#the-built-in-types) are written in it, and a type of your own goes through the
same code as a built-in one. [Writing your own](#writing-your-own) has five worked examples.

The Engine knows these kinds, so a design can hold types and `ae plan` checks the names in them.
The authoring part [reads a type and lays it out](reference.md#laying-out-a-structure-type), and the
kind [`bridge`](reference.md#bridges) builds from any bridge type.

## Words

| Word | Meaning |
| --- | --- |
| Line | The path a structure follows, its own or the stretch of the element it carries |
| Station | One cell of the finished line's walk. Stations are counted from 0 at the start of the structure, whether it starts at the first corner or partway along the line. A tunnel's structure runs from portal to portal, collars included |
| Length | The number of the last station. A structure of 109 stations has length 108 |
| Deck | The surface a bridge carries, its own or its host's. Its height at a station is the height of the line there |
| Soffit | The lowest cell of the deck at a station |
| Guide | A named line along a structure, at its own height and to one side of it |
| Role | A name for a block, which the kit defines |
| Bearing | The highest natural rock block of a column of ground that has two more under it, as Earthworks tells rock from soil. Soil, loose blocks and anything built do not bear, so a column of a structure goes down through them. A support or an abutment of a bridge can ask for [other ground](#supports) |

Every distance along a structure is in stations and every other distance is in blocks. On a run
along x or z a station is a block. A run on a slant has a station for each step along x or z, so 12
stations at 45 degrees are about 8.5 blocks.

## Names

A type gives names to its own guides, supports and slots and uses them in its other records. The
Engine checks those when it reads the design: a name that nothing in the type defines is `AE2520`
`undefined_name`, and one defined twice is `duplicate_name`. Guides and supports share one scope,
`guide`, so a brace can run from either. Slots have a scope of their own.

`part`, `brace`, `section`, `cap`, `footing` and the other fields marked "kit" below name things in
the kit. Each structure picks its own kit, so the Engine cannot check them. The solver does, and a
name the kit lacks stops the solve with the name, the type, the kit and the kit's file. Every name
is asked for before anything is laid, also one the line builds nothing of, such as the footing of a
support that has no place on it. Nothing stands in for a missing name. The file of a default kit is
written `library:path`. The Engine gives no component the path that a design wrote, so such a kit is
told by the structure whose `kit` names it.

The solver asks the Engine for a section at each station where it draws one. The blocks of a kit are
written for a line running east, and they are turned to the way the line runs at that station. A
cell painted with a brace takes the block for the slope of the line's leg, turned the way the leg
climbs. The grid is the same at every station, since a section's `bay` changes nothing that is built.
A role is laid as the kit writes it.

On a bend, a station's section is turned to the heading that the Engine gives the station, which
counts a leg at 45 degrees as east or west. The Engine reads each cell of an arc by itself, so beside
such a leg one cell can read north or south between two that read east. An arc turns one way, from
the heading of the leg before it to that of the leg after it, and the stations along it never go back
to a heading they have left or take one that is not on that way. Each arc is judged by itself, over
the stations from the middle of the straight part of the leg before it to that of the leg after it,
or as far as a sharp corner or an end of the line. The station in the middle between two arcs has
the heading of its leg, also where the arcs leave hardly anything straight there. A structure that
carries part of a line has the headings of the whole line.

## Where things are

### Sides

Guides and supports say which side of the structure they belong to in `side`.

| `side` | Where `across` counts from | Direction |
| --- | --- | --- |
| `center` | The line | To the right, looking along the line |
| `left`, `right` | The outermost column of the structure on that side | Outward, so 0 is the edge column, 1 is just outside it and -1 just inside |
| `both` | As `left` and `right` | Two mirrored copies, one on each side |

The copies are mirrored in where things stand and how high. The Engine lays a sloped brace cell by
cell and rounds a half one way, so the cells of two mirrored lines can differ by one where the slope
passes exactly between two blocks.

The structure's outermost columns are those of the deck of a bridge, the top of a wall without its
coping, and the clear space of a tunnel. A thing placed from an edge stays with that edge on any
width. A thing placed from the line, and how wide a thing is, do not change with the deck, so not
every type fits every width.

A thing more than one block wide has `wide` columns. At `center` they are centered on `across`, with
the odd one to the right. At a side they run inward from `across`, so `across` is always the
outermost one.

### Heights

A guide's `base` says what its heights count from. It has a height at every station and climbs with
the line.

| Kind | `base` | Height 0 |
| --- | --- | --- |
| `bridge_type` | `deck` | The surface block of the deck |
| `bridge_type` | `soffit` | The lowest cell of the deck, or of its [underside](#undersides). -1 is directly under it |
| `wall_type` | `top` | The highest block of the wall, not counting its coping |
| `wall_type` | `foot` | The lowest block of the wall's front, not counting its footing. With a batter it is the one in the column that stands furthest out |
| `tunnel_type` | `floor` | The lowest clear cell |
| `tunnel_type` | `crown` | The highest clear cell |

Heights are worked out exactly and rounded once, to the nearest whole block, with halves going up.
The height of the line, the shape of the guide and any share of the length are added before that one
rounding.

Where a guide, a drawn section or a bridge's own deck changes height from one station to the next,
its column at the higher of the two also fills the cells down to the lowest cell of the other. The
two then share a face, and a climbing beam has no break in it. Each unbroken run of cells in a
column of a section is joined by itself, in the role of its lowest block, and only into cells the
section leaves empty.

These joining cells count for nothing else. A lowest cell, here, in a soffit or at the top of a
support, is taken without them. The deck of a host is read as it stands. Nothing else is joined, so
the foot of a wall, the lining of a tunnel and the cap of a support change height in a plain step.

### The edge of a step

A kit may give a role of a bridge's deck section a second one, its step role, with `_step` after the
name, such as `curb_step` beside `curb`. It says what stands at the edge where the deck steps. A curb
that is a top slab leaves a half block of air under itself over the lower level, and a full block as
`curb_step` closes it:

```text
curb = "minecraft:polished_andesite_slab[type=top]"
curb_step = "minecraft:polished_andesite"
```

A column of the deck has a step where a column that shares a side with it has a lower surface, read
from the blocks as they are built. A column that the section gives no surface has none. In such a
column, each block of `curb` takes `curb_step` where the deck it is part of is higher than the one
beside it. Over a step of one block that is the column's own curb, and the cell that joins the climb,
level with the lower curb, stays. Over a step of more blocks, the joining cells above the lower curb
change too. A role under the surface, such as a fascia, changes in the same columns, since the deck
it is part of is the one over it.

If the bridge's path turns anywhere in plan, the solver also checks for steps within a column
along the whole bridge, including its straight stretches. Where two stations of the same pass
put their surfaces one block apart in the same column, the higher block takes its step role
even when the columns beside it are level with it. The lower block keeps its own state unless
it too is at a step. A second row that the section draws under the surface is no such step.

* It is decided for each column, not for each station. In a bend one station has several columns at
  the outer edge. Each takes the step block where a lower surface lies beside it or directly below.
* The step block is laid as the kit writes it. It is not turned to the line, so give it a block that
  looks the same every way, such as a full block.
* It is a block of the deck's edge like the one it replaces, to the check and to everything that
  stands on it. Slots keep their places.
* Two decks are of one pass of the line where their places along it are close together. Where the
  line passes over or beside itself, the deck of the other pass is no step, however near its height.
* A gap takes blocks away and changes none, so a block beside a gap is as on the whole deck. Two
  kinds of block can differ, with step roles or without: one that a brace crosses, and one that two
  stations share.
* Over a step of more than one block, only the blocks that the deck already has change. No block is
  added where a column has none.
* Only a bridge with a deck of its own has it. The edge of a carried deck is the host's.
* A kit without a step role is drawn as without this rule, and so is a level line.
* `_step` at the end of a role name is taken, for every role of the kit, also one that a wall or
  another type sharing the kit uses. Where a section of a bridge's deck draws the role named before
  the `_step`, the role is that role's step role. A role that ends in `_step` and that a section
  draws is still drawn like any other.

A step role that nothing would draw for a bridge stops the solve of one with a deck of its own: no
section or part of the kit draws it, the bridge's type does not name it, and no section of the kit
draws the role it belongs to. A wall or another type with the same kit may name it, and the bridge
stops all the same, so a role that only they use needs a name that does not end in `_step`. A section
without the role is fine where another section of the kit has it.

### Slabs over supports

After the steps, gaps and sections are laid, each top slab of the bridge's own deck directly over
a leg, cap or abutment takes `type=double` where the block has that state. It keeps its other
states except that it holds no water. A bottom slab, a full block and a block with no double form
stay as they are. The cell immediately below has to be part of the bridge's support. A guide,
brace or the ground alone does not close the slab. This rule applies to level and climbing decks
alike and leaves a carried deck to its owner. The [underside](#undersides) under a carried deck is the
bridge's own, and takes it too.

The Engine works out the connections of neighboring blocks from these finished faces. For
example, an iron bar beside a double slab can now join it.

### Places along the line

A fraction from 0 to 1 names a place along a structure: 0 is its first station, 1 its last, and the
fraction `t` is `t` times the length. [Spacing](#spacing) gives places too. A place can fall between
two stations. What stands there is put on stations in this way:

* Something one station long takes the nearest station. Halfway between two, it takes the one nearer
  the middle of the structure.
* Something `long` stations thick covers the `long` stations whose middle is nearest its place. When
  two choices are as near, it takes the one nearer the middle.
* When both choices are also as near the middle, it takes the earlier one. That happens only to
  something at the exact middle.
* What would reach past either end of the structure is moved in until it does not. Something longer
  than the whole structure stops the solve.

For a place in a span, the middle is that of the span. With these rules a symmetric type gives a
symmetric structure, except for a thing at the exact middle whose thickness does not fit there: an
odd length has two middle stations and an even one has one.

A guide or a stretch that ends at `1/2` of an odd length ends at the lower of the two middle
stations, and one that begins there begins at the upper one.

Something several stations long that needs one height, as a support does under a guide, takes the
height at its middle station. When it has two, it takes the one nearer the middle of the structure,
or the earlier one when both are as near.

## Bridge types

```text
bridge_type through_arch {
  max_span = 160
  guides = [
    { name = rib side = both across = 2 up = -9 up_middle = 3 share_middle = 1/8 wide = 2 deep = 4 part = rib },
    { name = edge side = both across = 1 },
    { name = under side = both across = 1 base = soffit up = -1 },
    { name = rail side = both }
  ]
  supports = [
    { part = springing at = 0 to = rib side = both across = 2 long = 3 footing = footing },
    { part = springing at = 1 to = rib side = both across = 2 long = 3 footing = footing }
  ]
  braces = [
    { brace = hanger from = rib from_across = -1 to = edge where = above every = 6 },
    { brace = post from = rib from_across = -1 to = edge where = below every = 6 },
    { brace = crossbeam joint = crossbeam_joint from = under to = under to_side = opposite every = 6 }
  ]
  slots = [{ name = parapet follows = rail up = 1 every = 1 }]
}
```

Over a length of 108 this is an arch whose ribs are 4 deep, stand just outside a deck of any width,
start 9 blocks below it and rise to 3 + 108/8, which rounds to 17 blocks above it. It has hangers
where the ribs are above the deck, posts where they are below it and a crossbeam under the deck
every 6 blocks.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `supports` | Records | None | What holds the bridge up |
| `heads` | Records | None | The [steps of the tops](#the-top-of-a-support) of supports. Bridges only |
| `guides` | Records | None | The named lines of its shape |
| `points` | Records | None | The [points](#points) that guides go through |
| `sections` | Records | None | Kit sections drawn along guides |
| `braces` | Records | None | Straight members between guides |
| `slots` | Records | None | Places other elements bind to |
| `max_span` | Integer, 1 to 4096 | No limit | The most stations between two neighboring supports, not counting their own |
| `abutment` | Role, kit | The `part` of the first support | What the wall under each end of the deck is built of. A type with abutments and no supports has to give it |
| `abutments` | `both`, `start`, `end`, `none` | `both` | Which ends of the deck stand on an abutment |
| `abutment_bearing` | `rock`, `ground` | What the first support stands on, or rock | What the abutments stand on |
| `floating` | `no`, `yes` | `no` | Whether blocks may stand with no path to the ground |
| `clear_over_deck` | Integer, 0 to 384 | 4 | The blocks over the deck that nothing beside it may take, 0 for none |
| `underside` | Role, kit | None | The block that [covers the deck from below](#undersides) |
| `underside_deep` | Integer, 1 to 16 | 1 | How many blocks deep the underside is. Only with `underside` |

The bridge and the ground decide the size of an abutment, so a type gives only its role and what it
stands on. `start` is the end at the structure's first station. An end without an abutment is open:
the deck there hangs from the last support before it, which is no span, so `max_span` does not count
it and the review gives its length. No evenly spaced repeated support stands at an end, open or not.
A support with `at = 0` or `at = 1` can, and so can one with [`spacing = fixed`](#supports). A type
with `abutments = none` writes neither `abutment` nor `abutment_bearing`.

With `abutment_bearing` left out, the abutments stand on what the first support's `bearing` names, and
on rock where that support has `bearing = none` or the type has no support.

An abutment counts as a support for `max_span`, and so does a station where natural ground lies
directly under every column of the deck. A solve that finds a longer gap stops and gives both
numbers.

With `floating = yes` the check does not ask for a path from each block to the ground. Everything else
it asks stays.

A guide or a support beside the deck may not stand over it within `clear_over_deck` blocks above it,
its outermost column apart, and nor may a brace from them. A gantry beam lower than that needs a
lower value on the type, or on its [own record](#braces).

### Undersides

A deck is often one block thick, so its surface and its markings show from below. `underside` names
a role of the kit that covers it, `underside_deep` blocks deep. It lies directly under the lowest
cell of the deck in every column of the deck: the host's columns under a carried deck, and the
type's own under a deck of its own. It is therefore as wide as the deck under it, and a gap in the
deck stays open below too. Where the deck steps, the underside fills the step as the deck does: from
one station to the next under a deck of its own, and between columns that share a side under a
carried deck. Where rock already stands in its place, it sets nothing there, as a cap does, and the
rows for an earthwork hold that rock. It is a setting of the type and works under any host.

With an underside, the [soffit](#heights) is its lowest cell. Guides with `base = soffit`, supports,
caps, abutments, the rows for an earthwork and the clearance over a road or water all count from
there, so they move down together. One row does not: in a column of an end that the carried element
holds in its own formation, the end holds the element's height, since an earthwork takes one height
in a column. A guide that counts from `deck` keeps its height: an arch rib under the deck stays
where it is and passes through the underside as it passes through the deck.

Most types need no other change. One exception is a brace beside the deck, outside its columns, whose
end counts from the soffit and is held only at the height it has without an underside, as a post's
end may be on a guide with no part of its own. The underside covers no column outside the deck, so
the end moves down past what held it and the solve stops with `braces_reach_both_ends`. Raising the
end by the underside's depth, with `from_up` or `to_up`, closes the gap.

Another exception is a type whose braces or members reach from a guide counted from the deck to the
soffit, as `std_truss` and `std_suspension` do among the shipped ones: the chords or girders count
from the deck and the crossbeams from the soffit, so the underside is what joins the two. Where rock
comes up into the rows of the underside, as at a bank of bare rock, it sets nothing there, and the
solve can stop with `braces_reach_both_ends` or `nothing_floats`. Neither message names the
underside or the rock. Raising the guide, or the end of the brace, by the underside's depth solves it.

A guide beside the deck that counts from the soffit moves down with it, and into a bank of rock it
can stop with `nothing_floats` too.

Under a carried deck in a cutting about four blocks deep or deeper, an earthwork that fits the
bridge covers the rock held at the ends of the deck with soil. The next solve finds no rock there
and sets the underside, so a second plan writes a few blocks at the ends of the deck.

The underside counts as the deck where two parts [reach one cell](#which-cell-wins). A guide,
section or slot that counts from `deck` and lies where the underside is gives way to it, as it would
to a thicker deck. To hang something under it, count from `soffit`.

This type is `std_piers` with two layers of the kit's `beam` under the deck:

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
```

Without `underside`, nothing is added under the deck. Of the shipped types only `std_flared` has one.

### Supports

A support is a column from what it holds down to [bearing](#words). A bridge can have several
entries: the towers of a suspension bridge are one and its anchorages another.

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `name` | Name, defines `guide` | None | A name for braces and slots to use |
| `part` | Role, kit | Required | What the column is built of |
| `every` | Integer, 1 to 4096 | | Repeats the support at about this many stations from the middle of one to the middle of the next |
| `spacing` | `even`, `fixed` | `even` | How `every` is laid out |
| `start` | Integer, 0 to 4096 | 0 | With `spacing = fixed`, the station of the first support's middle |
| `at` | Number, 0 to 1 | | Stands it once, at this fraction of the structure |
| `least` | Integer, 1 to `every` | Half of `every`, rounded up | The closest two repeated supports may come |
| `within` | Integer, 0 to 4096 | 4 | How many stations a support with `at` may move either way to find ground |
| `long` | Integer, 1 to 64 | 2 | Thickness along the line |
| `wide` | Integer, 1 to 33 | 2 | Thickness across it |
| `side` | `center`, `left`, `right`, `both` | `center` | Which side it stands on. `both` makes two legs |
| `across` | Integer, -64 to 64 | 0 | Where it stands across the line |
| `to` | Name, refers to `guide` | The deck | The guide it holds up |
| `rise` | Integer, -384 to 384 | 0 | How far its top is above what it holds. 0 is no rise |
| `share_rise` | Number, -4 to 4 | 0 | Adds this share of the structure's length to `rise` |
| `cap` | Role, kit | No cap | A beam across the top, a [crosshead](#the-top-of-a-support) |
| `cap_deep` | Integer, 1 to 64 | 1 | How deep the cap is |
| `cap_out` | Integer, 0 to 64 | 0 | How far the cap reaches past the deck on each side |
| `footing` | Role, kit | No footing | A wider base under each column |
| `footing_out` | Integer, 1 to 16 | 1 | How far the footing reaches past the column all round. It is cut off at the ends of the structure. Beside the column, in a column of a bridge's deck, it ends under the deck, so that none of it stands over the road |
| `footing_deep` | Integer, 1 to 64 | 1 | How deep the footing is |
| `bearing` | `rock`, `ground`, `none` | `rock` | What its legs stand on. Bridges only |
| `down` | Integer, 1 to 384 | | How many blocks a leg with `bearing = none` reaches from its top. Bridges only |

Exactly one of `every` and `at` is given. A support with `at` stands at that place. Repeated ones
stand at the places that [even spacing](#spacing) gives. A bridge has one at each place but the
first and the last, whether or not an abutment stands there.

`spacing` and `start` belong only with `every`, and `start` only with `spacing = fixed`. A brace
takes `start` with either spacing and counts places with it. A support counts stations.

With `spacing = fixed`, the middle of the first support is `start` stations from the first station
of the structure, and each next one is exactly `every` further, as long as the whole support lies on
the line. There are no bays and nothing is rounded. Of an even `long`, the station at `start` is the
earlier of the two middle ones: where the structure starts at station 0, with `start = 5`, a support
2 long covers stations 5 and 6, and one 4 long covers 4 to 7. A place where the whole support would
reach past either end has none, and no support is moved in from there: with `start = 0`, one 3 long
first stands at `every`. A `start` beyond the line gives no support. If the type has a `max_span`,
the solve then stops as for any other gap, and otherwise the review gives the longest span. No place
is dropped for being the first or the last, so a support can stand at an end of a bridge, in its
abutment. `start` counts from the first station of the structure, so the same type on a line drawn
the other way has its supports elsewhere. The review names a support by its
[middle station](#places-along-the-line), which for an even `long` in the first half of a bridge is
the later of the two, so `start = 5` reads there as station 6.

A support with `bearing = rock` goes down to [bearing](#words). With `ground` it stands on the highest
block of rock or soil that does not fall, one deep, so it stops on a flat of dirt. Gravel, sand and red
sand fall, and nothing built counts. With `none` a leg reaches `down` blocks, its top included, and
ends in the air, or sooner on such ground. It is never left out for want of bearing, and the rows of
the check about bearing do not ask about it. It holds nothing up from the ground either, except where
its lowest block stands on ground that a `ground` support would take. `down` belongs with `none` and
is required there. A leg that ends in the air keeps `clear_over_water` over water, as it keeps
`clear_over_road` over a road. One that reaches into the water stands in it.

For a bridge this includes the lower deck of its own road where it comes back under or beside
the bridge. A support keeps clear of that deck as it does of a road in `crosses`. The approach
at either end stops at the first band that no longer touches the deck, or after one deck width
of stations, whichever comes first.

The top of a support, which has a rise when `rise` or `share_rise` is not 0:

* With neither `to` nor a rise, its highest block is directly under the soffit. With a cap, that
  block is the cap's.
* With `to` and no rise, it is directly under the lowest cell of that guide.
* With `to` and a rise, it is the rise above the guide's height. A rise of 3 ends 3 blocks above the
  guide's highest cell.
* With a rise and no `to`, it is the rise above the surface of the deck.

A leg keeps its size on a bend and on a slant: it is a clean rectangle of `wide` by `long` blocks
along x and z where one fits, and follows the line where it would stand in the road, stick out from
under the deck or miss what it holds. The rectangle lies around the block of the leg's middle offset
at its middle station, `long` in the direction the line runs there, and of an even size the extra
block lies where a leg on a straight line has it. A leg under the deck whose rectangle would reach
out from under it moves toward the line by whole blocks, the fewest that bring it under, before it
gives the rectangle up. Where one leg at a place cannot have its rectangle, or two would share a
column, every leg at that place follows the line, so that the two of a pair look alike. The legs of
a support with `at` follow it too where a rectangle of theirs would take a column that a leg or a
footing of another such support has, as that one finally stands, and two rectangles that would take
one column both follow. Footings may meet. The footing is the rectangle grown by `footing_out`. A cap follows the deck and also covers each column
of a leg whose rectangle is not what the line's own stretches give, at the offsets the cap covers
and at its own heights, but never in the deck or over it. On a slant that rectangle stays square to
x and z under the cap.

Each column of a rectangle runs down to the ground it stands on, whatever its neighbors do. Ground
that rises into a leg leaves the columns it reaches shorter than the others, and a column may stand
on a ledge over a hollow that its neighbors go down into.

A support that rises past the deck has to stand beside it. Its columns run inward from `across`, so
two columns beside the deck are `across = 2` with `wide = 2`. With `across = 1` one of them would
stand in the edge of the deck.

The foot of a support is level, and each leg of a support with `side = both` has a level foot of its
own. The lowest block, or the footing's, is directly above the highest bearing under it that is below
the leg's top, and the cells between it and lower bearing are filled with the same role. The footing
is directly under the column. A support has no cell above its top, so nothing is set in a column
where the ground reaches that height. A leg sets nothing at all where it does so under every one of
its own columns: what the leg would hold up rests on the ground there. Rock that only the footing's
ring touches does not count, and a leg over a drop is built down to its bearing.

A support with `at` whose legs all set nothing in this way, and whose cap, if it has one, is held,
stays at its place, held by the ground. It counts as placed, and the review lists it as left out. A
repeated support that the ground takes moves to another station instead.

A cap is a crosshead: it runs across the whole deck, under the soffit. A support with `to` or a rise
takes no cap. Where
`cap_out` takes a cap past the deck, it passes over what stands in the open below it, and is barred
there only where it would take a built block or the natural ground that covers one.

A support with any block under a leg or its footing where nothing bears is left out whole: legs, cap
and footings. A support with `bearing = none` is not left out for this. The review says `no_bearing`
for each leg. It holds nothing, so neither `max_span` nor
`over = span` counts it. A solver that asks `Supports` where its supports can stand never meets this,
since every support of an answer has bearing under it.

A bridge's abutment stands on whatever bears under its columns. When nothing bears under any of
them, the solve stops and gives the station.

A station where natural ground lies directly under every column of the deck needs no support: a
repeated support wanted there that cannot stand is left out, where elsewhere it moves or the solve
stops, and `max_span` counts the station as bearing. Where this holds at every station of a carried
stretch there is nothing to bridge, and the review says so. The type is laid as usual.

A support's `at` or `every` is where the type wants it. A bridge's own `span` replaces `every` and
leaves `spacing` and `start`. A support with `at`, or one spread evenly, that would reach past
either end of the structure is moved in until it does not.

`Supports` in the authoring library decides where each one can stand, and the review says which moved
and why. A support moves when it would stand in a roadway, in a box that has to be kept, in water or
in something built, when it finds nothing to stand on, or so that `least` and `max_span` hold. A
repeated one moves at most `every` less `least` stations, and one with `at` at most `within`. A
repeated one is left out only when every station in that reach is barred by a roadway, a box, water
it may not stand in or something built that `crosses` names, and then `max_span` decides whether the
layout holds. A bridge does not leave one out for water, though: where `in_water = yes` would let
such a support stand somewhere in its reach, the solve stops and names the first of them along the
line. Where a station is free of those and still fails, the solve stops: it has nothing to stand on,
its cap does not clear water that the bridge may stand in, or a block in its place is neither natural
ground nor named in `crosses`. A support keeps clear of the blocks of a bridge in `beside` in the
same way: it moves, and where it has no place the solve stops and names that bridge.

What lies under natural ground is not in a bridge's way where the bridge lays nothing down to it, so a
tunnel or a cellar below the valley that a bridge crosses asks for nothing. A block that somebody built
under the deck is let be only where at least one block of natural ground lies between it and the lowest
block that the bridge lays in its column, be that of the deck, a cap, an arch or a brace. Otherwise it
stops the solve: a street, a house, a lining that shows in the open, one that the deck cuts down to or
one that a rib would reach. Beside the deck, where a cap, an arch or a brace can reach, the bridge may pass
over what stands in the open, and stops only where it would take a built block or what covers one.
Natural ground here is rock, soil, sand, gravel and bedrock, with what the assembly lists in
`extra_natural`, and plants, leaves, snow and water are not.

Name a tunnel in the bridge's `crosses` to keep the legs and footings clear of its lining from the
first solve. If a pier has no place clear of that tunnel, the solve stops and names it.

A column that a leg, a footing or an abutment stands in lets nothing be, whatever the support's
`bearing`, wherever its own blocks end and whether the deck covers it or not. A cap whose place would
reach down to a built block cannot stand there either. There are two exceptions, where a block
counts only if a support or its cap would stand in it. One is two bridges where one crosses the road
that the other carries, for the other's blocks under the deck of either. The other is two bridges
where one names the other in `beside`, for what the other carries clear of the ground
([Bridges beside each other](reference.md#bridges-beside-each-other)). A support moves off a taken
place where it has another within its range, and otherwise the solve stops and names the block. Where
the places that are left keep neither the least distance nor `max_span`, the stop says that and names
a block that took one.

When the solver moves a support that has `at` and `to` to find ground, every end of a built guide at
the same fraction moves by as many stations, so a cable still peaks over its tower. A guide that is
not built, such as the line of a parapet, stays as long as it was. Moving a support in at an end of
the structure moves no guide.

Whether a support may stand in water is not part of a type. The bridge says so with `in_water`.

A type that has only repeated supports is a viaduct. One that has only supports with `at` is one
span, or as many as it says.

Where a carried deck steps, its two levels share only an edge. A level stretch of it that no block
of the structure and no ground at least five blocks deep touches would hang free, so the structure
fills the steps beside it under the deck. It takes the block of the cap of the first support that
has one, or else of the first support, built guide or abutment. A type with none of these cannot
carry such a deck, and one whose cells may float gets no such block.

#### The top of a support

A support can meet what it holds in three ways. It can end flat, as a column does. It can have a
`cap`, a crosshead that runs across the whole deck and rests on every leg, as in `std_bents`. Or
its own top can be shaped, with the type's `heads`. Seen along the line, under a deck 9 wide:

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

Each record of `heads` is one step of the top of the support it names. The records of one support
are laid from the top down in the order they are written, and records of different supports may be
mixed.

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `support` | Name, refers to `guide` | Required | The support it belongs to, by its `name`. A guide is not one |
| `part` | Role, kit | Required | What the step is built of |
| `deep` | Integer, 1 to 64 | 1 | How deep the step is |
| `out` | Integer, 0 to 16 | 1 | How far it reaches past the column on all sides |
| `along` | Integer, 0 to 16 | `out` | The same, along the line only |
| `outward` | Integer, 0 to 16 | `out` | The same, across the line, the way that the support's `across` counts |
| `inward` | Integer, 0 to 16 | `out` | The same, across the line, the other way |
| `edge` | Role, kit | `part` | The blocks at its rim, such as stairs or slabs |
| `corner` | Role, kit | `part` | The blocks where two rims meet |

For a leg at `side = center`, `outward` is to the right of the line.

A step takes the place of the column's own blocks at its heights and reaches past them by whole
blocks, around the leg's rectangle, or along the line for a leg that follows it. The first step
starts directly under what the support holds, or under the cap where there is one. A step is level,
so on a climbing line the deck rises away from the part that reaches up the line, as it does from a
level cap.

Under the deck a step is cut off at the deck's outermost columns and at the ends of the bridge:
below the deck's surface it reaches neither beside the deck nor past an end. A bridge's
[gaps](reference.md#bridges) take the deck away and leave the steps there, as they leave the column.
A leg that is shorter than its steps ends where its foot is. No block of a step goes into ground
that carries the support. Soil and thin rock that do not carry it make way for a step, as they do for
the column.

A support finds its place with its steps counted, by the same rules as for a cap: it keeps
`clear_over_road` and `clear_over_water`, and it moves before the solve stops.

A step gives way to every column, cap, footing and abutment of the bridge, those of its own support
and of any other, whatever the order the supports are written in. Where the steps of two legs or of
two supports reach one block, it belongs to the one written first, and of two legs to the left one.
A step needs nothing under it: steps that touch each other stand where one of them touches a column,
a cap, the deck or another part of the bridge, or lies on rock that carries the support.

The rim of a step is its outermost row on each side that it reaches past. A rim is built of `edge`,
a block where two rims meet of `corner`, and the rest of `part`. Where the deck or the end of the
bridge cuts a rim off, the next row in does not become one. The
kit writes `edge` as it stands on the side toward the end of a line running east, and `corner` as it
stands at that side's right-hand corner, the south-east one. The solver turns both for the other
sides and for the way the line runs. It turns what the kit writes: `facing`, `axis`, `rotation`
and the `north`, `east`, `south` and `west` properties.

A type has at most 64 steps for one support and 4096 records in `heads`. A record that names no
support of the type stops the solve with `support is X, which is not a support`.

A few shapes, each as the `heads` of the support `pier`. A flare widens in two steps:

```text
heads = [
  { support = pier part = pier out = 2 },
  { support = pier part = pier }
]
```

A stepped capital sets a flat plate over a step with a rim:

```text
heads = [
  { support = pier part = cap out = 2 },
  { support = pier part = pier edge = corbel corner = corbel_corner }
]
```

Brackets on two sides reach across the line and not along it:

```text
heads = [
  { support = pier part = pier along = 0 out = 2 edge = corbel },
  { support = pier part = pier along = 0 edge = corbel }
]
```

No role of the shipped kits is a stair. The last two examples need a copy of a kit with two
more roles, here as upside-down stairs that face the column:

```text
corbel = "minecraft:stone_brick_stairs[facing=west,half=top]"
corbel_corner = "minecraft:stone_brick_stairs[facing=west,half=top,shape=outer_right]"
```

### Guides

A guide is a line that runs beside the deck at a height of its own. It can be built, as a rib or a
cable is, or only be a line for other records to use.

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `name` | Name, defines `guide` | Required | Its name |
| `side` | `center`, `left`, `right`, `both` | `center` | Which side it runs on |
| `across` | Integer, -64 to 64 | 0 | Where it runs across the line |
| `base` | See [heights](#heights) | `deck`, `top` or `floor` | What its heights count from |
| `over` | `structure`, `span` | `structure` | Whether it runs once along the structure or once in each span |
| `from`, `to` | Number, 0 to 1 | 0 and 1 | The stretch it covers. `from` is less than `to` |
| `up` | Integer, -384 to 384 | 0 | Its height at the start of its stretch |
| `up_middle` | Integer, -384 to 384 | On the straight line between its ends | Its height in the middle |
| `up_end` | Integer, -384 to 384 | `up` | Its height at the end |
| `share`, `share_middle`, `share_end` | Number, -4 to 4 | 0, 0 and `share` | Adds this share of the length to the height of the same name |
| `join` | `straight`, `steps`, `smooth` | `straight` | How its [points](#points) are joined. Only a guide with points has it |
| `part` | Role, kit | Not built | What it is built of |
| `wide` | Integer, 1 to 33 | 1 | How wide it is |
| `deep` | Integer, 1 to 64 | 1 | How deep it is, down from its height |

Height along a guide without [points](#points):

* With neither `up_middle` nor `share_middle` it is a straight line from one end to the other.
* With `share_middle` and no `up_middle`, the middle starts halfway between the two ends, their
  shares included, and `share_middle` is added to that.
* With either, it is the parabola through its two ends and its middle. For heights `a`, `m` and `b`
  at the start, middle and end, the height a fraction `t` of the way along is
  `a + (4m - 3a - b)t + 2(a + b - 2m)t²`. `t` is 0 at the station where the guide's stretch begins
  and 1 at the one where it ends, after both are put on stations.
* A share is of the length of the whole structure, or of the span when `over = span`. It is not of
  the guide's own stretch, so two guides that meet can be given the same height there. A share lets
  one type fit any length: `share_middle = 1/8` is a rise of an eighth of the length.

A guide simply stops at the end of its stretch. Nothing is added there, and a brace, section or slot
is left out where a guide it uses does not run. Guides that should join end and begin at the same
fraction with the same height.

With `over = span`, a guide is repeated in each span, and its fractions are of that span. A span is
the stations between two neighboring supports of the same entry and does not include the supports'
own. The first span starts at the structure's first station and the last one ends at its last. The
length of a span is one less than its number of stations, as a structure's is. Only
entries with `every` divide a structure into spans, and a type that uses `over = span` has exactly
one of them. An aqueduct is a rib with `over = span`.

#### Points

A guide goes through any list of points with the records of the type's `points`, each of which
names its guide:

```text
guides = [{ name = rib side = both across = 2 up = -4 join = smooth part = rib }]
points = [
  { guide = rib at = 0 },
  { guide = rib at = 1/4 up = 9 across = 3 },
  { guide = rib at = 3/4 up = 9 across = -1 },
  { guide = rib at = 1 }
]
```

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `guide` | Name, refers to `guide` | Required | The guide that goes through it. A support is not one |
| `at` | Number, 0 to 1 | Required | Where it is, as a share of the guide's own stretch |
| `up` | Integer, -384 to 384 | 0 | The height there |
| `share` | Number, -4 to 4 | 0 | Adds this share of the length to `up` |
| `across` | Integer, -64 to 64 | 0 | Moves the guide across there, outward for a guide on a side |

A guide has 2 to 64 points, in the order it passes them: each has a greater `at` than the one of the
same guide before it. Records of different guides may be mixed. The guide's own `up` and `share`
are added to every point, and its `across` to every point's `across`. It cannot have `up_middle`,
`up_end`, `share_middle` or `share_end`. Before the first point and after the last, their height and
distance hold. A point's `share` is of the same length as the guide's, and with `over = span` the
points repeat in each span, as shares of that span.

`join` says how the points are joined. Height and distance are each worked out exactly at every
station of the stretch and rounded once, with halves going up, so two mirrored sides are alike. The
pictures show a guide seen from the side, 33 stations long, through points at 0, 1/4, 1/2, 3/4 and
1 with `up` 0, 8, 8, 2 and 6.

`straight`, a straight piece from each point to the next:

```text
  8         #########
  7        ##       ###
  6       ##          ##           ##
  5      ##            ##        ###
  4     ##              ###    ###
  3    ##                 ## ###
  2   ##                   ###
  1  ##
  0 ##
```

`steps`, each point's height and distance held up to the next point. A station exactly at a point
takes that point, so steps at the same shares from both ends lie a station apart:

```text
  8         ################
  7         #              #
  6         #              #        #
  5         #              #        #
  4         #              #        #
  3         #              #        #
  2         #              ##########
  1         #
  0 #########
```

`smooth`, a cubic through all the points, in Hermite form. Its slope at an inner point is that
between the two neighbors, and at an end that of the first or last piece. Two points make a
straight line. The curve can pass above the highest point or below the lowest:

```text
  9           #####
  8         ###   ###
  7       ###       ###
  6      ##           ##            #
  5     ##             ##         ###
  4     #               ##       ##
  3    ##                ##    ###
  2   ##                  ######
  1  ##
  0 ##
```

A built guide stays in one piece, face to face, where it changes `across` too. Of two neighboring
stations, the one farther out, at the center the one farther right, also takes the columns back to
the innermost one of the other, as the higher one [fills a climb](#heights). Where its columns
overlap nothing may need adding. On a bend or a slant the cells of two neighboring columns can meet
only corner to corner at those stations, and then the stations beside them take both columns too,
until they meet face to face. Where this would take a cell of a tunnel's clear space, or one over
the deck [that no join may take](#points), the station nearer in takes the columns out to the
farther one instead, with the stations beside it as before.
A drawn [section](#sections) moves with the guide and is not filled
across in this way, so a section one block wide breaks where its guide moves.

What uses the guide follows it. A brace, a section and a slot take its `across` at their own
station, and a [support](#supports) whose `to` names it stands under it: the support moves across by
as much as the guide has at the support's middle station. A guide with `side = both` moves only the
support's leg on the same side, and a support at the center stays. A support with `at` cannot hold
up a guide that has `over = span` and moves across.

A support's move along the line takes the ends of a built guide with it, and a guide that moves
across can then stand elsewhere over the other supports. A bridge places all its supports again
with those moves until none of them changes, so each is judged where it is built. A support that
then finds no place stops the solve as any other does, and so does one that has not come to rest
after eight rounds. A support that finds no place takes, for the next round, the free place nearest
to where it was wanted as though nothing else had moved. A bridge can therefore stop although
another free place for one of its supports would have held. Writing that support's `at` nearer to
the other place solves it.

Whether a guide is beside the deck, for [braces](#braces) and for the
[check](reference.md#check), is judged at each station, and so it is for a brace on it, at the
station of that end, and for a support under it, where it stands. Where the points have the guide
over the deck it is as a guide written there, and where they have it beside the deck no part of it
may stand over the deck. So a guide can start beside the road and lean in over it, as an arch rib
does. A block that joins two stations, the ones that fill a climb among them, may stand over the
deck where the guide at one of the two is over it, and then no lower than the lowest block of the
guide at that station. So a step from a low place beside the road to a high one over it is filled at
the high station, where the fill stays above the road, and a solve stops where neither station can
take it. A guide that would take a cell of a tunnel's clear space stops the solve as any guide
does.

Points say where a guide is, and what the deck and the supports of a bridge do stays as it is for
any guide. Across a [gap](reference.md#bridges) a guide is laid as over a whole deck, its joins
included, and there is no deck there to keep clear. At an open end it runs to its last point. A
support with `bearing = none` whose `to` names it hangs from where the guide holds it, and moves
across with it. Neither `floating` nor the request's `max_step` moves a guide.

### Sections

A record here draws a section of the kit along a guide, or one block of a role. Use a section for a
member with more than one block in its cross-section, such as a box chord, and `part` for a single
block, such as a light.

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `section` | Section, kit | None | The section to draw |
| `part` | Role, kit | None | The role of one block to draw in place of a section |
| `follows` | Name, refers to `guide` | Required | The guide that its `at` cell, or the block, lies on, also where [points](#points) move it |
| `across` | Integer, -64 to 64 | 0 | Moves it across, outward for a guide on a side |
| `up` | Integer, -384 to 384 | 0 | Moves it up |
| `every` | Integer, 1 to 4096 | At every station | Draws it only at a spacing |
| `spacing` | `even`, `fixed` | `even` | How `every` is laid out |
| `start` | Integer, 0 to 4096 | 0 | With `spacing = fixed`, the station of the first one's middle |
| `long` | Integer, 1 to 64 | 1 | How many stations each one covers when it has `every` |
| `into_deck` | `no`, `yes` | `no` | Whether it takes the place of a bridge's deck under its surface. Bridges only |

A record has exactly one of `section` and `part`. One with `part` sets one block at each station it
is drawn at, at the guide's height there, moved by `across` and `up`. It is as a section of one
block is, so [which cell wins](#which-cell-wins) holds for it. It is not
[joined on a climb](#heights), so where the guide changes height the blocks of
two stations do not share a face. A member that has to be unbroken is a guide with a `part`.

With `every`, it is drawn at the places that [even spacing](#spacing) gives, one at each end of the
structure included. `spacing` and `start` belong only with `every`, and `start` only with
`spacing = fixed`. They mean what they mean for a [support](#supports): the middle of the first one
is `start` stations from the first station of the structure and each next one is exactly `every`
further, a place where the whole of its `long` stations would reach past either end has none, and of
an even `long` the station at `start` is the earlier of the two middle ones. So a section with the
`every`, `spacing`, `start` and `long` of a fixed support stands at the places that the type wants
that support, on a line of any length. `long` left out is 2 for a support and 1 for a section, so
such a section writes it. It does not follow a support that the solve moves, or a
spacing that a bridge sets with its `span`.

A guide with `side = both` gets the section as it is drawn on the right and mirrored left to right on the left.
Only the grid is mirrored, not the states of its blocks. A section whose blocks have a left and a
right hand needs two guides, one on each side, and a kit section for each.

With `into_deck = yes` a record reaches into the bridge's own deck: a cell that it and the deck
both reach, below the row of the deck's surface, is the record's. A crosshead whose upper course
lies in the deck is one. It never takes a cell of the surface row or of anything above it, and it
says nothing of a carried deck, whose cells are the host's. A guide that runs inside the deck builds
nothing there, so the record takes that cell from the deck too. A cell of air in such a section
clears the deck's underside there. A bridge's [gaps](reference.md#bridges) take the deck away and
leave what the record had of it.

A section of air clears the blocks of brace lines that it reaches, since it comes before them in
[which cell wins](#which-cell-wins). It does not clear the [joints](#joints) of those lines, which
give way to every block but air, so they stay in the cleared room.

The section of a bridge's own deck is not here. The bridge picks it with its `section` member, and a
bridge that carries something has none.

### Braces

A brace is a straight run of cells from a point on one guide to a point on another. Hangers, truss
diagonals, rafters, stays, crossbeams and the solid spandrel of a stone arch are all braces.

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `brace` | Brace, kit | Required | The kit entry that gives its blocks |
| `joint` | Brace, kit | No joints | The kit entry whose blocks close its lines, see [joints](#joints) |
| `from`, `to` | Name, refers to `guide` | Required | The guides or supports it joins |
| `from_across`, `to_across` | Integer, -64 to 64 | 0 | Moves an end across, outward for a guide on a side |
| `from_up`, `to_up` | Integer, -384 to 384 | 0 | Moves an end up |
| `to_side` | `same`, `opposite` | `same` | Whether it ends on its own side or on the other one |
| `every` | Integer, 1 to 4096 | | Repeats it at a spacing |
| `spacing` | `even`, `fixed` | `even` | How `every` is laid out |
| `start` | Integer, 0 to 4096 | 0 | How many places to leave out, counted from the ends |
| `step` | Number, -64 to 64 | 0 | How many places along it ends |
| `at` | Number, 0 to 1 | | Lays it once, at this fraction |
| `reach` | Number, -1 to 1 | 0 | How much of the length along it ends |
| `where` | `any`, `above`, `below` | `any` | Lays it only where `from` is above or below `to` |
| `clear_over_deck` | Integer, 0 to 384 | Every line is laid | The clear blocks a line has to leave above a bridge's deck, see below |

The kit's brace entry has four blocks, and the Engine picks one by the slope of each line: flat,
gentle, diagonal or steep. A type does not name them.

A brace is laid in one of three ways:

* With `every`, it repeats along the stretch where both its guides run. `step` says where it ends.
* With `at`, it stands once. `reach` says where it ends.
* With neither, one of its ends is a support, and it is laid once for each of them. `reach` says
  where the other end is.

A brace whose two ends are the same support joins its two legs. It has `to_side = opposite` and
neither `every`, `at` nor `reach`, and it is laid at each station of the support.

An end on a guide is at the guide's height, which is its highest cell. An end on a support is at the
highest cell of its outermost column, or at `center` of the column at its `across`. A brace between
two different supports has an `at` or an
`every`.

A brace between two guides that both have `side = both` is laid on each side. With
`to_side = opposite` it is laid once, from the left guide to the right one, and both its guides need
`side = both`. A brace with one end on such a guide and the other on a guide with another `side` is
laid from both.

Within the clear height above a bridge's deck, a brace whose two ends are on things beside the deck on
one side may stand over the outermost column and no further in, its joints too, or the solve stops at
`roadway_is_clear`. The clear height is the record's `clear_over_deck` where it writes one, and the
type's otherwise, 4 unless the type says. Higher than that a brace may pass over the road, as a stay
of a fan can. This shows on bends, since a brace runs straight between its ends and so cuts the inside
of a bend. A greater `across` moves it out, as the chords of `std_truss` stand at `across = 2`.

A record of `braces` in a bridge type can have `clear_over_deck` of its own, for lines that would cross
the road. A line is not laid where a block of it or of its joints would stand above the top of the deck
in its column with fewer clear blocks than that between them. This holds on level, climbing and bent
lines alike, and whatever an assembly sets. The other lines of the record are laid. A block in the
deck or under it does not count, so the member does nothing for a line that runs under the deck. A
record without it has every line laid, however low. That is the record's default, not the type's:
such a line beside the deck is still held to the type's `clear_over_deck` by `roadway_is_clear`.
With 0 on the record, every line is laid and held to nothing.

Beside the deck of a host, an end whose block is in a column of blocks that the deck stands in,
whether at the deck's height or over or under it, moves outward from the line a block at a time
until it is clear, at most two blocks. An end at the center stays. When both ends of a line are in
one column, they move together by the same amount, so a hanger stays upright. The rule for the
center comes first: when one of them is at the center it stays, and the other moves only until it
is clear by itself, so such a post can lean.

A line can still pass through the deck between two ends that are clear of it, as a level crossbeam
does under a climbing road. Where neither end's block is in a column of blocks that the deck stands
in, the line stays where it is and the host's blocks are left out of it, as a deck of the bridge's
own would take them. The other blocks are saved [one by one](formats.md#cells). Any other line that
would take a block of the host's deck stops the solve: one with an end in, over or under the deck,
which has no way out in two blocks.

A line is placed from a built column. Where a host's deck took every column that one of its ends could
be placed from, the Engine cannot lay the line as a brace, so the solver saves its blocks
[one by one](formats.md#cells). They are the blocks of the brace it would have been: the end stands
where it would have stood had the deck taken nothing, the blocks are turned the same way, and where
another part reaches one of them the same [part has it](#which-cell-wins). Only that line is saved.
Where there was none to begin with, at a station where bearing rock reaches the line, as where a
carried road runs into a hillside, the rock carries the deck and the line is left out. Elsewhere an
end at a guide that builds nothing there stops the solve.

Beside the deck of a host an end can also be left holding on to nothing, where it reaches the deck
along an edge only or where moving it off the deck took it away from what it was placed on. An end
is held when its block is set by a part that is no brace line, such as a chord, or when it shares a
face with the deck, with such a part's block, with a block or a [joint](#joints) of another line, or
with a block or a joint of its own line that shares a face with the deck itself. A block that the
end's own line takes too, as a block or as a joint, does not count as another line's, so two lines
that share blocks can each get a joining block that nothing needs, also over the road. A chord that
a line runs through on its way to its end holds it. A loose end, one that nothing holds, gets one
joining block, which has the part that its line has at that end, turned the same way. It is one of
the six blocks that share a face with the end, that nothing sets and that is not of the deck, of a
tunnel's clear space or its mouths, of a box that the structure [may not
touch](reference.md#a-structures-line-and-stretch), or a place of a slot.

A block that stands over a block of the deck in its own column is where what runs on the deck goes,
so it is the last resort. The blocks that do not stand over the deck are looked at first, and of
those that share a face with the deck too, the first in this order is taken:

1. toward the line
2. toward the middle of the structure
3. away from the middle
4. away from the line
5. below
6. above

The order is in terms of the line at the end's station, so it is the same whichever way the
structure runs. An end on the line has nothing toward it or away from it, and takes the two along
the line first, then the one on the right, then the one on the left. At the middle station itself,
the way the station faces counts as toward the middle. An end that was moved off the deck and finds
none takes, in the same order, the first of them that shares a face with another part of the
structure. Only when this gives no block are those over the deck taken, by the same two rules. An
end with no block to take stays as it is, as some crossbeam ends of an arch or a truss bridge do on
a climbing deck 3 or more blocks thick. Where two ends ask for one block, it has the part that
[two lines](#which-cell-wins) meeting there would give it.

A line is left out when a guide it needs does not run where it ends, or when `where` rules it out.
`above` is where the point on `from` is higher than the point on `to`, and `below` where it is
lower. Where they are level, only `any` lays it. `where` looks at the points after they are moved by
`from_up` and `to_up`.

#### Joints

The Engine holds a block only where it shares a face with a block that is held. The blocks of a
sloped line meet along edges or at corners, so a truss web or a stay without joints is loose. The
bridge's own check `nothing_floats` then stops the solve. The Engine gives blocks of the design's
own that are left floating the warning `AE4091`, which stops no solve, and keeps `AE4090` for blocks
that the design does not own. A record with `joint` closes those gaps.

`joint` names a brace entry of the kit, whose four blocks are the joints of a flat, a gentle, a
diagonal and a steep line. Where two blocks of a line in a row share no face, the Engine lays joints
in the blocks between them. They lead from the lower of the two to the higher one block at a time:
first along whichever of X and Z the whole line runs farther (X when both are equal), then along the
other, then up. So a joint is never above the lower of the two blocks, and the line with its joints
is connected face to face from end to end. A joint takes the part of its line's slope and is turned
as the line is.

A joined line is a block thicker where it steps. In the shipped kits, a sloped line of stairs has an
upside-down stair under each step, which gives it a stepped underside, and a line of logs has a log
there. Where the web of `plain_stone` is of stairs, it has a plank under each step instead: a web
can pass over a parapet of walls, and the Engine cannot tell what an upside-down stair over a wall
does to its post. A level line that runs across the grid, as a crossbeam does under a road on a
slant, gets a block in the corner of each step.

A joint gives way to every other block of the structure, except air. So a [section](#sections) of
air clears the blocks of a line but not its joints, which stay in the cleared room. Beside the deck
of a host no joint stands in a block of the deck. A line with a joint that would take such a block,
or one that is saved [one by one](formats.md#cells), is saved block by block, joints and all. A
joint that would take a block of a tunnel's clear space stops the solve.

A joint stands where the Engine puts it, also when that is over the road. On a slanted road a brace
that runs close beside the deck, joints included, can stand above the deck's outermost column, as low
as one or two blocks over it, and a rail placed there conflicts (`AE3004`). A rail, or anything else
that stands on the road, one column in from the edge does not meet them, on a bend either: within 4
blocks of the deck a solve with a stay that far in stops at `roadway_is_clear`. Where the road needs
the outermost column, make the deck a column wider on each side and leave the rail where it was. A
wider deck alone does not help, since the structure moves out with it.

Leave `joint` out where no line of the record slopes or runs across the grid, as with a hanger or a
post that stands upright: there is no gap to close. A crossbeam is level, but it runs across the
grid wherever the road does, so the crossbeams of the shipped types name a joint.

#### Spacing

Supports, sections, braces and ribs that repeat stand at places along a stretch, numbered
from 0 at its first station. For a brace that is the stretch where both its guides run, or each span
for guides with `over = span`. For the others it is the structure.

With `spacing = even`, a whole number of equal bays fits the stretch:

1. For a stretch of length `L`, the number of bays `n` is `L / every`, rounded to the nearest whole
   number with halves going down, and at least 1.
2. If `n` is even, one of them stands in the middle, which it can do only when `L` is even and it is
   an odd number of stations long, or `L` is odd and it is an even number long. A brace is one
   station long. Otherwise `n` becomes the odd number next to it that is nearer to `L / every`, or
   the lower one when both are as near.
3. Place `k` is at `kL / n`, which is put on stations [as every place is](#places-along-the-line).

So 108 stations with `every = 6` have 18 bays of 6. A length of 47 with `every = 6` has 7 bays of 6
or 7 stations, the same from either end.

With `spacing = fixed`, place `k` is at `k` times `every`, and the last place is the last of these
in the stretch. The result is not symmetric.

`start` leaves out that many places at each end with `even` spacing, and at the beginning only with
`fixed`. That is for braces: a [support](#supports) and a [section](#sections) have `start` only with
`fixed`, and it is the station of the first one's middle and not a number of places.

`step` counts in bays and can be a fraction: `step = 1` ends at the next place and `step = 1/2`
halfway to it. The place where a line ends is worked out exactly and then put on a station. An end
at the exact middle of an odd length goes to the middle station nearer to where the line starts. A
line whose end lies outside the stretch is left out.

A type that leans its braces one way, such as `step = 1` alone, is not symmetric. Give it a second
brace that leans the other way, or guides that each cover half of the structure.

#### Reach

`reach` is a share of the length of the structure, forward when it is above 0 and back when it is
below. It is rounded to the nearest station with halves going toward 0. From a support, it counts
from the last station of the support when it goes forward and from the first when it goes back, so a
fan from a tower is the same on both sides. With `reach = 0` the brace is laid at each station of
the support and is as thick as it is.

### Slots

A slot is a row of places along the structure that something else can stand at, such as a lamp on a
parapet. A `fixtures` element names it, and so can a part kind of another extension.

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `name` | Name, defines `slot` | Required | Its name |
| `follows` | Name, refers to `guide` | Required | The guide or support it runs along |
| `across` | Integer, -64 to 64 | 0 | Moves it across, outward for a guide on a side |
| `up` | Integer, -384 to 384 | 0 | Moves it up. 1 is on top of the guide |
| `every` | Integer, 1 to 4096 | 1 | The spacing of its places. Without `spacing`, counted from the start of the line, which for a structure that carries another element is the start of that element |
| `spacing` | `even`, `fixed` | None | How `every` is laid out over the structure. Needs `every` |
| `start` | Integer, 0 to 4096 | 0 | With `spacing = fixed`, the station of the first place, counted from the first station of the structure |

The Engine's slots count from the start of a line and have no start of their own, so without
`spacing` a slot's places are not centered. A structure that carries another element is on that
element's line, so those places are at multiples of `every` along the host, wherever the structure
begins. Leave `every` at 1 where a `fixtures` element will choose among them, since it has a spacing
of its own.

With `spacing` written, the places are over the structure's own stations and are those where a
record of [`sections`](#sections) with the same `every`, `spacing` and `start` stands: `even`
divides the structure into equal bays with a place at each end, and `fixed` stands them `every`
apart from `start`. The Engine is then given the cells of those places alone, as a slot with a
spacing of 1. A `fixtures` element that names such a slot takes every place with `every = 1`, or with
`every` left out. A larger `every` still counts from the start of the line and not from `start`, so
it takes only the places at its multiples, and the solve stops where there is none.

A slot that follows a guide with `side = both` becomes two of the Engine's slots, with `_left` and
`_right` added to its name. A `fixtures` element that names the slot without either uses both.

At a slot of a structure with a roadway, [fixtures](reference.md#parts-that-face-the-road) face
the roadway by default. At a slot with no roadway, and at a place where neither side has roadway
in reach, the named part keeps the slot's facing. Write `faces = line` to keep it at every place.

A slot needs cells to stand on. It is left out where its guide is not built and lies on no cell of
the structure's own, so a bridge that carries a road has no slot along the road's deck. A slot that
follows a support has a place at each station of it that `every` reaches, so it usually has
`every = 1`.

A leg that keeps its size may stand turned from the line, and then it is not in the sweep that the
Engine lays a slot along. A structure with such a leg has every place of its slots in the solved
file. The Engine's slot stands one distance across and up from the cells it follows, so it has only
the places that a cell of their own station is that far from, in a built column or in a turned leg.
A part that binds with `on` and `slot` gets those, and
[`HostSlots`](reference.md#the-slot-points-of-another-host) gives all of them.

### Which cell wins

Where two parts of one structure reach the same cell, the first of these that has the cell keeps it:

1. The deck, with its underside
2. Guides, in the order they are written
3. Sections, in the order they are written
4. Caps, columns and footings, in the order the supports are written
5. Abutments
6. The steps of [support tops](#the-top-of-a-support), in the order the supports are written
7. Braces, in the order they are written
8. The [joints](#joints) of the braces, in the order they are written

So a tower passes through its cable and a crossbeam ends at the rib without either being cut. A
bridge's section with [`into_deck = yes`](#sections) goes before the deck in the cells under the
surface.

The deck of a host belongs to another element, and the Engine reports two elements that set one
cell. So cells of a host's deck are left out of the structure, and a brace line that would take one
stops the solve unless [both its ends are clear of the deck](#braces). The clear space of a tunnel
is left out too, and every brace line that would take a cell of it stops the solve.

The Engine lays a section over the whole of a station's stretch, so a stretch that reaches such a
block is left out of the sweep and its other blocks are saved [one by one](formats.md#cells). Where
two stretches left out reach one block, the higher rank in the list above has it, and between equal
ranks the column nearer the center, the right one before the left.

Beside a bend the Engine also fills the holes between the sections of two neighboring offsets. A
stretch that is left out takes such a block with it when it was one of the two, so a block that only
this filling gave, and that is gone, is saved as a single cell too, with the part it had. Host's
deck and clear space stay out.

## Wall types

[Copy style](reference.md#copy-style) can write a wall type and its kit from a built wall. Take
the path from the summary. Its heights give the top of the body, under the coping. Where the top
follows the crest, the path sets the line and the ground sets the heights. If the ground has
changed, check the bearing and the height of the top before building.

```text
wall_type battered_retaining {
  part = wall
  thick = 2
  batter = 1/8
  courses = [
    { part = band deep = 1 from = top every = 5 },
    { part = plinth deep = 2 from = foot }
  ]
  coping = coping
  coping_out = 1
  footing = footing
  footing_deep = 2
  returns = 4
  faces = back
  guides = [{ name = crown side = right base = top }]
  slots = [{ name = coping follows = crown up = 2 every = 1 }]
}
```

This is a wall two blocks thick at the top. Its front leans back 1 block in 8, a band runs every 5
courses, and the ground behind it is held.

The line of a wall is the front of its top. The front is to the right, looking along the line, and
the thickness goes to the left. The ground a wall holds is behind it, on the left. To turn a wall
round, write its path the other way.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `part` | Role, kit | Required | What the wall is built of where nothing below says otherwise |
| `thick` | Integer, 1 to 33 | 2 | How thick the top is |
| `batter` | Number, 0 to 1 | 0 | How far the front steps out for each block down. `1/8` is one block in eight |
| `batter_back` | Number, 0 to 1 | 0 | The same for the back |
| `courses` | Records | None | Bands of another role |
| `coping` | Role, kit | None | A course on top of the wall |
| `coping_out` | Integer, 0 to 8 | 0 | How far the coping reaches past the wall at the front and the back |
| `footing` | Role, kit | None | A wider base under the wall |
| `footing_out` | Integer, 1 to 16 | 1 | How far the footing reaches past the foot of the wall at the front and the back |
| `footing_deep` | Integer, 1 to 64 | 1 | How deep the footing is |
| `returns` | Integer, 0 to 64 | 3 | How many blocks the wall turns back at each end where the ground behind falls away. 0 is never |
| `bearing` | `rock`, `ground`, `none` | `rock` | What the wall goes down to |
| `least_courses` | Integer, 1 to 384 | 3 | The fewest courses the wall has at a station. It goes deeper to reach them |
| `top` | `crest`, `line` | `crest` | Whether the top follows the ground or the line |
| `top_up` | Integer, 0 to 384 | 0 | How far the top is above the ground's crest when `top = crest` |
| `top_height` | Integer, 1 to 384 | None | How far the top is above the line. It wins over `top` and `top_up` |
| `faces` | `none`, `back` | `none` | Whether the wall holds ground |
| `holds` | `nothing`, `water` | `nothing` | Whether the wall holds water |
| `supports`, `guides`, `points`, `sections`, `braces`, `slots` | Records | None | As for a bridge, with the differences below |

A wall can give `returns`, `top`, `top_up`, `top_height`, `faces` and `holds` itself. Its own value
wins over the type's.

The top:

* With `top = crest`, it is `top_up` blocks above the highest natural ground at that station in the
  two columns beside the wall's top, the one in front of it and the one behind. A wall that holds
  water and faces back reads the one behind alone, since a lake may be dug in front.
* With `top = line`, it is at the height of the line.
* With `top_height`, it is that many blocks above the line, so a level path gives a level top. A
  wall with both a `top` and a `top_height` uses `top_height`.
* A coping goes on top of that. It adds a block to the height.
* Where the top is set from a line that climbs, its stations take the [steps of a climbing
  line](reference.md#steps-of-a-climbing-line). Beside a bend or on a slant two stations of different
  heights can share a column. The column is as high as the higher one, and the lower one's coping can
  take its top block.

A wall is unbroken from its top to bearing along its whole length. Each column goes down to its own
[bearing](#words) and has no gap on the way. `bearing` says what bears it, as on a support: `rock`
is rock three blocks deep, `ground` is one block of rock or soil that does not fall, and with `none`
the first natural rock or soil of any kind will do. A column has at least `least_courses` courses, so
where bearing is higher than that the wall goes into the ground to reach them. It also goes down to
the top of the station beside it, so that a wall that steps is one piece.

At a depth of `d` blocks below the top, the front stands `d` times `batter` blocks further out than
it does at the top, rounded down to a whole block. The footing is the lowest `footing_deep` blocks of
every column, and of the columns `footing_out` past the foot at the front and the back. Past the
foot the footing goes at least as deep as the column it widens, so that uphill of a wall it is cut
into the ground. A return is as thick as the wall.

The footing and the foot of the wall are one body. Each step of a batter comes up at least as high as
the footing's courses beside the foot, so a step that is shallower than they are, or that the ground
buries, has those courses all the same. Where such a step bears higher than those courses reach, it
stays as it is.

The stations of a slanted or bent line, and those of a return, do not step together, so they can leave
one column between two others that is lower than both: a slot of ground inside the foot, or a notch in
the face or the top. In a wall with a footing that column comes up to the lower of the two, with coping
where both of them have it, and no higher than the top of its own station, so a top that follows the
ground still steps with it. Where nothing bears under it, it stays open. So does the space between
the two returns of a short wall, which is the ground that they hold. A wall without a footing is
laid as its stations ask, so a quay or a barrier on a slant can keep such a notch. On broken ground the
columns beside one another can stand at very different heights, and those steps stay.

On a slant or bend the footing can go under the ground and come out again at its edge. In each row
along the wall, including the outermost, a buried stretch one or two columns wide between two
exposed columns of the footing comes up to the surface, at most to the top of its own stations.
The footing stays buried under a longer hump, beyond the last exposed column at either end and under the
ground held behind a retaining face. Ground outside the footing and between the two returns stays
open. The wall closes any new notch among the raised columns by the same rule as before.

The blocks that join and close are checked as the rest of the wall is. Where somebody has put
something in the place of one of them, a torch, a chest or a rail say, the solve stops at
`cells_allowed` and names the cell.

A wall with a column, a return or a step of its batter included, under which nothing bears stops the
solve and gives the station. One cell of the column's stretch with nothing under it is enough, as it
leaves out a support. Where something bears there but too high for `least_courses`, the stop names
that member of the type. Ground that stands at or above the wall's top does not end the wall, which
is laid inside it. A step of a batter or a return that the ground buries that way is left out, and
has no coping. Where the wall has a footing, such a step of a batter still has the footing's courses,
as said above. Coping is laid on a column that reaches the top, or at most `coping_out` beside one,
where it joins the wall by a face. Where the top steps on a slant, a block of coping that would
touch the wall by an edge only is left out.

`faces = back` gives the earthwork beside the wall a face to slope away from, along its back.
`holds = water` makes the wall count as the bank of the water beside it. Every cell of the columns
under its top, up to the level it holds, has to be a full block that neither falls nor is
waterlogged, what is under them has to be tight, and past each end water from the front cannot get
behind the wall. The level is the block under the coping, or the wall's own `water_level`. A quay has
`faces = back` as well and a dam only `holds = water`. [Walls that hold
water](reference.md#walls-that-hold-water) says how a lake fits one.

### Courses

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `part` | Role, kit | Required | What the band is built of |
| `deep` | Integer, 1 to 64 | 1 | How many courses it is |
| `from` | `top`, `foot` | `top` | Which end of the wall it is counted from |
| `offset` | Integer, 0 to 384 | 0 | How many courses to leave before it |
| `every` | Integer, 1 to 384 | Once | Repeats it, this many courses from the start of one band to the start of the next. It is more than `deep` |

Courses run at a height measured from the top or the foot at each station, so they step where the
wall does. Where two bands meet, the later record wins.

### What differs from a bridge

* A guide's `base` is `top` or `foot`.
* A support is a buttress or a pier beside the wall. It needs no `to`. With neither `to` nor a rise,
  its top is level with the wall's. A rise with no `to` counts from the top of the wall and can be
  below 0. Repeated supports stand at every place, the first and the last included. A wall shorter
  than `least` has one, in the middle. Where two places of one record would share their stations,
  as on a wall of a few stations, the ones that fit are laid. With `spacing = fixed` they stand as
  [on a bridge](#supports), and a short wall has none in the middle.
* A support has no `cap`, `cap_deep` or `cap_out`.
* A guide has no `over`, and a type has no `max_span`, since a wall stands on the ground along its
  whole length.
* A wall's own body comes first in [which cell wins](#which-cell-wins), as a bridge's deck does.
  The blocks that [join its footing to its foot, close its slots and fill pockets](#wall-types) come last, so a
  support, a guide or a section keeps each cell that it has.

## Tunnel types

[Copy style](reference.md#copy-style) can write a tunnel type and kit from a built tunnel.
Use the path in the summary. Where the lining has an irregular cross section, set the named
`section` on the tunnel itself. The type's `lining` gives the default for a tunnel without
that setting.

```text
tunnel_type brick_bore {
  method = bored
  clear_height = 7
  lining = [
    { part = lining },
    { part = lining where = roof },
    { part = invert where = floor }
  ]
  rib = rib
  rib_every = 6
  guides = [{ name = roof base = crown up = 1 }]
  sections = [{ part = lamp follows = roof every = 8 }]
  portal = portal
  portal_form = headwall
  portal_up = 2
  portal_out = 3
}
```

This is a bore 7 blocks high and as wide as what it carries. It has walls one layer thick and a roof
and floor of two, with a rib every 6 blocks and a light set into the roof every 8.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `method` | `bored`, `covered`, `either` | `bored` | How it is built. `either` bores where there is cover enough and uses the covered method elsewhere |
| `clear_width` | Integer, 1 to 65 | The width of what it carries | The width that stays clear. A tunnel with a path of its own needs it, also when a `section` draws its lining. A tunnel that carries something cannot be narrower than its deck on either side of the line |
| `clear_height` | Integer, 2 to 64 | 7 | The height above the line, including any blocks the carried road holds above its deck |
| `min_cover` | Integer, 2 to 384 | 2 | The least ground over the roof |
| `max_void` | Integer, 0 to 4096 | 32 | The most stations in a row that a bore may run through a cave or other void, which it lines as a tube that stands by itself |
| `lining` | Records, at least one | Required | The layers around the clear space, from the inside out |
| `rib` | Role, kit | No ribs | A ring that takes the place of the first layer on each side |
| `rib_every` | Integer, 2 to 4096 | 6 | The spacing of the ribs |
| `rib_long` | Integer, 1 to 64 | 1 | How many stations a rib covers. It is less than `rib_every` |
| `portal` | Role, kit | The `part` of the first lining layer | What a portal of a form is built of |
| `portal_form` | `headwall`, `collar`, `flush` | `headwall` | The shape of a portal |
| `portal_up` | Integer, 0 to 64 | 2 | How far a headwall or a collar stands above the roof |
| `portal_out` | Integer, 0 to 64 | 3 | How far it reaches past the lining on each side |
| `portal_section` | Section, kit | None | A section that draws each portal, in place of the four members above |
| `portal_long` | Integer, 1 to 64 | 1 | How many stations a portal of `portal_section` covers at each mouth |
| `guides`, `points`, `sections`, `braces`, `slots` | Records | None | As for a bridge, with the differences below |

A tunnel can give `min_cover` itself, and its own value wins. Neither may be below 2, since
the tunnel checks for at least two blocks above the passage where it asks for ground. A tunnel can give `clear_width` the same way.

The ground over the roof of a bore is the first run of at least `min_cover` solid blocks on each
other over its lining, or the longest run where none is that long. Air, plants and what grows in a dry
cave over the roof are passed over, and the count starts anew above them. Water, lava, any other block
that does not fill its cell and the top of the assembly end the count. `max_void` is about something
else: the stations in a row where the bore itself runs through a void.

The [`tunnel`](reference.md#tunnels) kind bores a type with `method = bored`, builds a type with
`method = covered` as a [box under restored ground](reference.md#covered-tunnels), and chooses
between the two by station for `either`, and builds a [portal](#portals) at each open end.

### Lining

| Field | Type | Default | Meaning |
| --- | --- | --- | --- |
| `part` | Role, kit | Required | What the layer is built of |
| `where` | `all`, `roof`, `walls`, `floor` | `all` | Which sides of the clear space it covers |

A layer is one block thick and goes round the box that the clear space and the layers before it
make. Its roof and its floor lie directly above and below that box and are as wide as it, or one
block wider on each side when the layer has walls too. Its walls stand directly beside the box and
are as high as it. So a layer's own corner belongs to its roof or its floor, and the example has two
layers of roof as wide as each other. Between them the layers have to cover all four sides, since a
lining has no gap to the ground outside. A tunnel that carries something keeps its host's deck and
puts its floor under it. The floor's first layer also takes every other block of the deck's rows
between the walls, so a deck narrower than the clear space, or a host line that climbs, leaves no
gap. A deck wider than the clear space on either side stops the solve, since a tunnel has to hold
what runs through it.

The roof, ribs and lights follow one section across the road. A raised walk, a slab on a climb or
another block that the road holds inside the opening takes some of that height. At least two blocks
must stay clear above the highest such block in each column. The tunnel leaves those blocks to the
road, as it does the deck. It reads the road's formation and excludes claims that clear a cell, keep
it open or mark a spill. The host uses `Formation.Builder.clear` for cells it only clears above its
deck and `Formation.Builder.hold` for blocks it builds there. The tunnel counts unmarked held cells
as blocks of the road in every formation version.

The Engine lays each offset along its own line, so a sharp bend can leave a block beside the clear
space that no layer reaches. Last of all, every block that shares a face with the clear space and is
neither clear space, host's deck nor anything the structure builds is saved as a
[single cell](formats.md#cells) of the lining. It is part of the floor where it lies under a clear
block, else of the roof where it lies over one, else of a wall, and takes the innermost layer that
covers that side, or the cell of the kit's section nearest that side. The two mouths stay open. A
face of the clear space is a mouth's when the block beyond it is past an end along the way out, no
further from that end along X or Z than the clear width and one block, and the step to it leads
further that way. The way out of an end is the direction of the leg of the line that the line's next
station past the end is on, so at a corner it is the leg on which the line goes on. Where the line
stops at the end, it is the direction of the leg there. A block whose every face on the clear space is
a mouth's is left open.

Past an end of a tunnel that carries something, the deck there belongs to its host. A block of the
deck is past an end when the station of the host's line nearest to it is past the end, by no more
than the clear width and one. Over such a block, as high as the clear space, the tunnel lays nothing:
no lining, no single cell, no rib and no block of `sections`. A column that the tunnel clears stays
the tunnel's.

A tunnel whose `section` names a section of the kit draws its lining from that instead, and the
type's `lining` is not used. The section's empty cells have to hold the clear width and height,
and so the deck of anything the tunnel carries.

Ribs are spaced [evenly](#spacing) over the stations left after taking out each portal's stations.
A headwall or collar takes one station, a drawn portal takes `portal_long`, and a flush or buried end
takes none. Where too few stations remain for a whole rib, there are no ribs. A rib never takes
clear space.
Each station of a rib gives one line across the floor and the same line across the roof, with a
column up each wall. On a slant or bend the line follows the lining one block at a time, with
successive blocks touching at least at a corner. A rib keeps out of the face of a headwall or collar.
Where a rib and a block of `sections` meet, that block stays.

### Lights

The records of `sections` keep their spacing over the built stretch. They leave out the stations of
each portal, including any part of a light that would fall there. Guides and slots keep their places,
but a slot has none at the stations that the front of a slanted mouth stands in.

A light of one block is a record of [`sections`](#sections) with `part`, on a guide that stands where
the light goes. One in the roof follows a guide with `base = crown` and `up = 1`, as in the example
above. This type has a light in each wall instead:

```text
tunnel_type wall_lit {
  lining = [{ part = lining }]
  guides = [{ name = light side = both across = 1 up = 3 }]
  sections = [{ part = lamp follows = light every = 8 }]
}
```

`across = 1` on a side is the column just outside the clear space, which the first layer of the
lining takes, so each light sits flush in a wall, three blocks above the lowest clear cell.

On a slant or a bend two offsets can share a block, so the block of a `part` record can be one that
the clear space has too, by way of a neighboring station or offset. Beside the clear space it can be
one of a carried deck in the same way. Such a block keeps whatever of its station's stretch is free.
Where none of it is, it takes the block next to it outward from the line: further across for one
beside the clear space, higher or lower for one over or under it. So a light stays flush in the wall.
Where that block is not free either, as in a sharp bend where the two legs run into each other, the
light is left out. The lining and the ribs keep every block that a light does not take, and a slot
that follows the wall keeps its place where a light stands. A kit section is a drawing and does not
move: on a slant or a bend, its blocks that fall in the clear space are left out.

A light of several blocks, such as one on a bracket, is a section of the kit that the record names in
`section`, placed so that it stays out of the clear space. A light that something else places is a
[slot](#slots) instead, which a `fixtures` element uses.

### Portals

A `headwall` is a wall one station thick across the mouth, founded as every wall is, with a face for
the earthwork outside. A `collar` is a ring around the mouth one block longer than the bore, for a
tunnel that comes out of a cliff. `flush` ends the lining at the ground and builds nothing more. The
solver finds where a portal stands, so a type cannot say.

A bored end is left out from the end of the line inward up to the first station from which the type's
`min_cover` is there. Those stations are the approach: they get no lining, rib, light or slot, and
ribs, lights and slots are spaced over what is built. A station short of cover within the clear width
and two of the mouth belongs to the approach as well, since the edge of the cover is ragged on a
slant or a bend. Where an earthwork fits the tunnel and a mouth has a square face or a frame of even
width, the earthwork cuts the ground before that front, so it does not count there, and the mouth
stands as far out as the stations behind the front have their cover. Thinner cover further in stops
the solve, and so does a line that never reaches the cover. A covered end is the end of the line,
since its earthwork gives the cover. A type with `method = either` covers a thin station, so its ends
are the ends of the line too.

An end gets a portal where stations were left out, where the road that the tunnel carries runs on past
it, or where the two blocks straight ahead of the line there, from the floor up, are not solid natural
ground, so a fence or a post before a mouth does not take its portal away. Any other end faces ground
and gets none, and neither does an end where, by its design, another tunnel carries the same road on
from the next station: the two are one bore. A bored tunnel can leave its first stations to its
approach there, and its summary then says so. A `collar` stands one station further
out than the first station with cover, where the line has one there, and that station needs no
cover.

A headwall reaches `portal_out` past the lining on each side and `portal_up` over the roof. Its
columns beside the clear space go down to [bearing](#words) on `rock` with three courses or more, as
the columns of a wall do, and its lintel lies on them. The mouth stays as wide and as high as the
clear space, short of a block's jag: where one of the two shapes below crosses a slanted line, a
block of it can reach into the edge of the clear width by less than a block. Past an end that
carries a road, nothing of a portal stands over the deck up to the clear height, except that the
front of a slanted mouth can take a column or two at the deck's edge, beside the clear width. Where
the line leaves a mouth at a slant to x and z, a headwall or collar takes one of [two
shapes](reference.md#tunnel-portals). On a bend that is more than a shape allows, and on a slant
where neither shape has room, its front follows the stations: where their offsets skip a column seen
from the front, the portal fills it from the floor to the top of its face, or over the clear height
alone above the opening. The portal also fills gaps between its front and the lining. The front row
of a tunnel's own floor across the opening takes the `portal` block as a sill. A tunnel that carries
a road keeps the road's floor.

These three are short ways to write common portals. A type with `portal_section` draws any other from
a section of the kit, and gives no `portal`, `portal_form`, `portal_up` or `portal_out`.

* The section is drawn at each open end, over the first and the last `portal_long` stations of the
  structure, with its `at` cell on the line, as a lining's `section` has it. A `portal_long` of more
  stations than the structure has stops the solve.
* It may reach outside the lining on every side. Its cells over the clear space have to be empty, or
  the solve stops and names `portal_section`.
* Portals come last in [which cell wins](#which-cell-wins), so where the section reaches a block of
  the lining, that block stays.
* What stands outside the lining is met by an earthwork by the same rule as a headwall.
* The feet of a portal are what its section draws in its lowest filled row. Each column with a block
  in that row outside the lining goes down from it to [bearing](#words), in the role of that block,
  as a headwall's columns do. Draw a wall down to that row where it should reach the ground.
* A column whose lowest block is higher stays as drawn, open underneath, so a hood, a cornice or a
  side arch hangs as it is written. A portal with no block in its lowest filled row outside the
  lining is not founded at all.
* When that row is over the clear space, each unbroken piece of it is taken by itself. Where one of
  its columns stands on the lining or is level with it, the lining carries the piece and none of
  it is founded. So a portal that is only a cornice hangs from the lining. A piece that nothing
  carries is founded as above.
* A block of air is not founded and fills no row. Air that the section draws directly under a foot is
  filled by its founding. Ground that bears nothing under a founded column stops the solve.
* A section of a kit is one grid across the line with no depth, so there is nothing to mirror front
  to back. Both mouths get the same grid, its right to the right of the line, with its blocks turned
  to the way the line runs there. A block with a front faces the same way along the line at both
  mouths, so it faces out of one and into the other, and a grid with a left and a right hand looks
  reversed at one mouth when both are seen from outside.

### What differs from a bridge

* A guide's `base` is `floor` or `crown`.
* A type has no `supports` and no `max_span`, and a guide has no `over`. A tunnel is held by the
  ground around it.
* The clear space comes first in [which cell wins](#which-cell-wins). A guide, section or brace that
  would take a clear cell stops the solve and names the record. After the braces come the ribs, the
  lining and the portals.

## Lock types

```text
lock_type wide_lock {
  clear_width = 9
  gate_thick = 2
}
```

A lock with this type has 9 blocks of water between walls 2 thick and gates 2 thick. A lock type
holds sizes alone: the blocks are those of the kit's `lock` section, or of the section that the lock
names.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `clear_width` | Integer, 1 to 64 | 5 | The blocks of water between the chamber's walls. A lock can give its own, which wins |
| `gate_thick` | Integer, 1 to 8 | 1 | How many blocks thick each gate is, along the path |
| `thick` | Integer, 1 to 8 | 2 | How thick the chamber walls and the head walls are |
| `margin` | Integer, 1 to 16 | 1 | How far the walls and gates stand above the upper water |
| `bearing` | `rock`, `ground` | `rock` | What the walls and sills go down to |

The [`lock`](reference.md#locks) kind builds from any lock type, and from `std_lock` when it names
none.

## Culvert types

```text
culvert_type wide_culvert {
  clear_width = 5
  clear_height = 4
}
```

A culvert with this type has a barrel at least 5 wide and 4 high. A culvert type holds sizes alone:
the blocks are those of the kit's `culvert` section, or of the section that the culvert names, and the
headwalls are of the `wall_type` that the culvert names in `headwall`.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `clear_width` | Integer, 1 to 64 | 3 | The fewest blocks between the barrel's walls. A culvert can give its own, which wins |
| `clear_height` | Integer, 1 to 32 | 3 | The fewest blocks from the floor to the roof. A culvert can give its own, which wins |

The solver builds a barrel wider or higher where the channel needs it. The
[`culvert`](reference.md#culverts) kind builds from any culvert type, and from `std_culvert` when it
names none.

## Weir types

```text
weir_type broad_weir {
  clear_width = 9
  crest = 2
}
```

A weir with this type lets water over a crest 9 blocks wide and 2 long. A weir type holds sizes
alone: the blocks are those of the kit's `weir` section, or of the section that the weir names.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `clear_width` | Integer, 1 to 64 | 3 | The blocks of water between the walls, the width of the crest. A weir can give its own, which wins |
| `crest` | Integer, 1 to 3 | 1 | How many blocks long the crest is, along the path |
| `thick` | Integer, 1 to 8 | 1 | How thick the side walls and the head walls are |
| `margin` | Integer, 1 to 16 | 1 | How far the walls stand above the upper water |
| `bearing` | `rock`, `ground` | `rock` | What the walls, sill and floor go down to |

The [`weir`](reference.md#weirs) kind builds from any weir type, and from `std_weir` when it names
none. A weir that is the [spillway of a dam](reference.md#a-dams-spillway) takes its crest from the
dam, so `crest` and `bearing` do nothing there.

## Conduit types

A conduit is a small lined passage under the ground: a sewer, a service tunnel, a drain. Its type is
a `tunnel_type`, of which a conduit reads a part and no more. A conduit without a `type` is a
`std_sewer`.

| Member | Type | Default | Meaning |
| --- | --- | --- | --- |
| `clear_width` | Integer, 1 to 65 | None | The width that stays clear. A conduit can give it itself, and its own value wins. One of the two has to |
| `clear_height` | Integer, 2 to 64 | 7 | The height that stays clear |
| `method`, `min_cover`, `max_void` | As for a tunnel | | As for a tunnel |
| `lining`, `rib`, `rib_every`, `rib_long` | As for a tunnel | | As for a tunnel |
| `section` | Section, kit | None | The section of the kit that supplies the blocks of the lining, for a conduit that writes neither `section` nor `clear_width` |
| `shaft_size` | Integer, 1 to 5 | 1 | The width of the clear space of a shaft, both along X and along Z |
| `shaft_cover` | Part, kit | `shaft_cover` | What closes the top of a shaft |
| `ladder` | Part, kit | None | What a shaft holds to climb by. A shaft of a type without one is empty |

A tunnel does not read `section`, `shaft_size`, `shaft_cover` or `ladder`. A conduit does not read
`portal`, `portal_form`, `portal_up`, `portal_out`, `portal_section` or `portal_long`, since it
builds no portals. A type with `guides`, `points`, `sections`, `braces` or `slots` stops a conduit
and names the member, since the conduit would not match its design.

### The cells of a conduit

The path is the floor that is walked on, as for a tunnel: the clear space starts one block over it.
The layers of `lining` go round the clear space as a [tunnel's](#lining) do, and each rib takes the
place of the first layer. Beside a bend or a slant, every block that shares a face with a clear block
and is neither clear nor lining is lining too.

Each end is closed with a cap: the cross-section of the clear space and the lining, repeated past the
end for as many blocks as the walls are thick. An end faces along X or along Z, whichever the leg at
that end runs further along, and along X where it runs as far along both. An end stays open where the
blocks just past it, as wide and as high as the clear space, are air or plants, with no ground over
any of them, and no other conduit reaches them or the cap.

The ground thins toward an open end, so from there the conduit needs no `min_cover` for as long as
the ground over it is less, and for at most 16 stations. The columns of the shafts, its own and the
others', are left out of the count. Somewhere along it a conduit with an open end has to have its
cover: one that has it nowhere stops, since it is not under the ground.

A conduit can be walked. Where its floor climbs one block, the column on the lower side of the step
is clear three blocks high, so that a passage two blocks high has headroom to climb it.

A conduit's `section`, its own or its type's, supplies blocks and nothing else. Which cells the
lining takes comes from `lining` alone. The section has to fill exactly the cells of the layers and
leave the clear space empty. A cell that it fills outside the layers, or leaves out of them, stops
the solve and names the row and the column.

A shaft goes up from the clear space at each station that the conduit's `shafts` names. Its clear
space is a square `shaft_size` blocks wide. Under a type without a `ladder`, one no wider than the
conduit stands against the right wall and a wider one is centered. Under a type with a `ladder` it
stands against a wall on which the ladder reaches from the floor to the top, one side of the square
in line with that wall. The walls are tried in this order, seen along the line: the right one, the
left one, the one ahead and the one behind. Where none of them is lined all the way, as beside a
passage that runs out from under the shaft, the solve stops and names the nearest station where one
is. Its walls are one block of the innermost layer that covers the walls. Where the shaft reaches past its passage, the blocks under it there that nothing else lines or keeps clear are of that layer too. The top is the highest natural
rock or soil of the column that the ladder stands in, so the cover lies level with the ground as it
was before the conduit: the blocks of the cover take that height, and the two blocks over each are
left free. The block at the origin of the part `ladder` stands against the ladder's wall in each
block from the floor to the top. It is turned to have that wall on its right, so on the right wall it
faces along the line, and the cover is turned the same way.

### Where conduits meet

Nobody owns a junction. Each conduit reads the path, the size, the shaft stations and the type of
every other conduit of the assembly, works out the cells of each as it works out its own, and
applies one rule to all of them. The rule depends on the designs alone: not on the ground, not on
what has been solved or built, and not on which conduit asks. So all of them come to the same
answer. A conduit that `carries` an element has no path of its own and takes no part. Nor does one
that cannot be laid, as one whose width takes it out of the assembly: it stops at its own solve.

Two words. The clear space of a conduit is the blocks that it keeps empty, and its lining the blocks
that it sets around them. The floor of a clear block is the lowest of the unbroken run of clear
blocks of the same conduit that holds it, in its column.

Two conduits meet in either of two ways.

* **Touching.** A clear block of one is a clear block of the other, or shares a face with one. The
  touches whose blocks lie next to each other, by a side, an edge or a corner, are taken together as
  one place. The place is a junction where the floors of one touching pair at least differ by no more
  than one block. A place without such a pair is a crossing without a layer, and both conduits stop.
* **End against wall.** From a clear block at an end of one, going straight out the way the end
  faces, every block up to the clear space of the other is a block of both linings, and the floors of
  the two clear blocks differ by no more than one. The blocks between them are opened: they are clear
  space.

At a junction each conduit keeps its own lining and leaves out every block that is clear space of any
conduit. Where the floor steps one block from one conduit to the other, the column on the lower side
of the step is opened to three blocks high. Every block that shares a face with an opened block and
is neither clear space nor lining becomes lining.

Each block has one conduit. A block that two would both keep clear belongs to the one whose name
comes first in code point order, and so does a block that two would both line, but for floors: a
block directly under a clear block belongs to the conduit that keeps that clear block, where it lines
the block too. So the walls or roof of one conduit take no part of the floor of another. Where
several keep the block above clear and line the one below, as where one runs out into the clear space
of another, the first of their names has it. The walls of a shaft
follow the names alone. A conduit neither sets nor claims a block that another has, so that two
design files do not contend for it.

What this gives:

| Case | Answer |
| --- | --- |
| Two ends that meet | A junction where the clear spaces touch, or where one cap stands for both ends. Two caps one behind the other keep them apart |
| An end that meets a middle | A junction where the end reaches into the other, or where its cap is the other's wall. An end one block short of that leaves two blocks between them and stays capped |
| Middles that cross | A junction at floors no more than one block apart. At other floors a layer of at least one block stays between the clear spaces, ground or lining, or both stop |
| More than two at one place | The rule takes them two by two. A block that several would set belongs to one of them, as above |
| Two side by side | They are joined for as long as their clear spaces touch at floors that meet. With a block of lining between them they stay apart, and that wall belongs to the first name |

A shaft of one conduit counts, for the others, as clear space that reaches up without end. A conduit
whose clear space is in it or shares a face with it, with a floor two blocks or more over the floor
of the shaft's conduit, stops both.

Where the clear spaces of two conduits touch at floors more than one block apart, both stop, though
they are joined elsewhere. Two that run side by side on a climb at different grades end so: move them
apart, or give one the other's grade.

A drain that meets another conduit has to be able to run into it. A junction at which every touching
pair has the drain's floor lower than the other's stops both.

## The structure and its type

A structure without a `type` uses `std_piers` for a bridge, `std_retaining` for a wall,
`std_bored` for a tunnel, `std_culvert` for a culvert and `std_sewer` for a conduit.

A solver does not pick the default. Each kind of structure declares it on its `type` member, with
`StructureMembers.declarations` and one of `BRIDGE_TYPE`, `WALL_TYPE`, `TUNNEL_TYPE`,
`Culvert.CULVERT_TYPE` and `CONDUIT_TYPE`, and the solver reads the element that
`elementOrDefault(StructureMembers.TYPE)` names. The Engine looks for
it among the elements of the assembly and of the libraries that `world.lock` locks, so a world that
never names a type still has one. A default that no locked library has is `AE2344` with the cause
`unknown_element`.

The solver checks what the Engine cannot. Each of these stops the solve with the type, the record,
the field and the value:

* a value outside its range, since the Engine takes a declared range only as advice to editors
* a record with neither or both of two fields that exclude each other, or a field that does not
  belong with the others
* `from` not less than `to`, or a guide that starts and ends at one station
* `over = span` without exactly one support that has `every`
* a point that names something other than a guide, a guide with one point or more than 64, or an
  `at` that does not rise
* `join` on a guide without points, or `up_middle`, `up_end`, `share_middle` or `share_end` on one
  with points
* a support with `at` whose `to` is a guide that has `over = span` and moves across
* a brace with no `every` or `at` and no support at either end
* two sections or slots with one name, once `_left` and `_right` are added
* a brace line with no built section at its station to be placed from, a host's deck having taken
  none and no rock reaching the line, or one that would take a cell of a tunnel's clear space, or of a host's deck with an end
  that is not clear of the deck
* a support longer than the structure, or a drawn section, a rib or a portal longer than it
* a tunnel with a path of its own and no `clear_width`
* a tunnel that carries something, with a `clear_width` or a kit section whose inside leaves part of
  the deck out on either side
* a kit section for a tunnel's lining or portal that does not leave the clear space empty, or
  lining layers that do not cover all four sides
* a slot whose places are not at one distance from the cells they can be placed from, which the
  Engine's one slot cannot say. This happens when the slot stands `across` or `up` from a guide, or
  follows one that is not built, and the column it has to be placed from does not run level with
  that guide, or does not move across as it does. Give the guide a `part` and write the slot without
  `across`, so that it stands on the guide's own cells, or move it to a column that runs level with
  the guide. A structure with a leg turned from its line is not stopped for this, since its solved
  file has every place
* a slot beside turned legs where no cell can be had for the Engine to lay it from
* a guide or a part further than 4096 blocks from its line
* an offset at which the line cannot be laid past a bend, or at which it leaves the assembly. A
  structure needs up to two blocks of room to the edge of the assembly past its ends
* `bearing = none` without `down`, or `abutment` or `abutment_bearing` with `abutments = none`
* nothing bearing under any column of an abutment, under a column of a wall or a headwall, or
  under a foot of a drawn portal
* nothing bearing far enough under a wall's top for it to have `least_courses`
* a bend beside which the Engine would fill a block of a host's deck or of the clear space, between
  two columns of the structure. Give the bend a radius or the structure another width
* a brace, a section, a part or a role that the kit lacks
* a section of the kit with a block that the Engine cannot turn to the way the line runs where it is
  drawn. A kit is written for a line that heads east, so this stops where the line heads another
  way. A cell painted with a brace is turned the way its leg climbs, so it can also stop on a leg
  that falls to the east
* more than 64 records in one member, or more than 4096 in `points` or `heads`
* more than 64 `heads` for one support, or one that names no support of the type
* a span over `max_span`

## What reaches the lowerer

A lowerer cannot read a type. The solver reads all of it, works out where everything is for one line
and writes that to the structure's [solved file](formats.md), with the type's digest. The lowerer compares the
digest, refuses with `stale_solution` when it differs, and otherwise turns the file into forms
without deciding anything.

These are read by the solver alone and leave nothing in the file but their results: `max_span`,
`abutments`, `abutment_bearing`, `floating`, `clear_over_deck`, `underside_deep`, `bearing`, `down`, `least`, `within`, `over`, `top`, `top_up`, `top_height`, `returns`, `method`, `min_cover`, every
`share`, `points`, `heads`, `join` and `where`. `faces`, `holds` and the footing also go into the formation that Earthworks
reads.

| In a type | In the Engine's forms |
| --- | --- |
| The structure | One `Form.Sweep` along its line, walked, with keys. For a structure that carries another element that is the whole line of its host, with a key without sections before the structure and one after it, and stations count from its start |
| A guide that is built | One `Section` for each of its columns in each key, from its height down to `deep`. The column at `across` has the guide's name, with `_left` or `_right` added for `side = both`. A key stands at both stations beside every change of height or of `across`, and where the guide starts and stops |
| A guide that is not built | Nothing. What uses it is placed from the built column on the same line when there is one, else from the nearest one inside that, else from the nearest outside. Inside and outside are both on the same side of the line, and the center counts as inside of either side, so nothing is placed from a column across the line. At `center` the nearest on the right comes before one as near on the left. The cell this gives is the guide's place there. An end of a brace or a slot that is moved across is placed in the same way. The solver names the columns it places things from |
| A support | Sections with the heights of its columns, in keys at the first station it covers and the one after its last. Its cap is a section of the same keys. The steps of its top are laid as its columns are. Its footing has keys of its own, `footing_out` stations wider each way |
| A kit section | A `Section` for each run of one role in each of its columns, at the stations it is drawn at |
| A record of `sections` with `part` | A `Section` one block high, at the stations it is drawn at |
| A brace | One `Brace` for each run of lines whose stations are evenly spaced and whose ends are the same distance from the sections they are placed from, with the four parts of the kit's brace entry, and the four of its `joint` entry when it names one. `step` and `start` are in stations there. A line whose column a host's deck took, that passes through the deck, or one of whose joints would take a block of the deck or one that is saved one by one, is no `Brace` but cells |
| A slot | One `Slot`, or two for `side = both`, with `follows` the name of the section |
| Courses, coping, abutments, lining, ribs and portals | Sections, as for a support |
| The clear space of a tunnel | Removals of the natural blocks in it, which the solved file records as intact ground |
| The open waterway of an open lock or a weir | Cells of air with the tag `water`, under a role of the envelope class that admits running water |
| The deck of a carried element | A `Form.Carrier` for each box of its columns along the structure's stretch, which sets no block |

The order in [which cell wins](#which-cell-wins) goes into the `tag` of each part. With equal tags
the Engine lets a later section win and a brace win over any section, which is the other way round.
A support's cap has its support's tag followed by `c`, so that the [check](reference.md#check) can
tell the cells of a cap from those of a column. Where two places of one support stand so close on a
climb that the cap of one and a column of the other reach one block, the later of the two tags as
text has it.

The Engine moves a section evenly between two keys that match in number, order, name and part, and
changes it in a step between two that do not. Two things follow:

* A height has a key at both stations beside each change. With a key at one of them, a level run
  would slope toward the next key.
* The solver writes the cells that [join a climb](#heights) itself, as sections with no name, and
  the Engine adds none. The Engine joins two neighboring sections only when their parts match, tag
  included. So the tag of every part in the key of an odd station ends in one more character, the
  same for all, and the tags are otherwise of one length, which keeps their order. That holds for
  walls and linings too, where a joining cell would stand in the rock or in the clear space.

## The built-in types

Every built-in type is written in this contract, with nothing added. They are in
[`library/bridges.ae`](../library/bridges.ae), [`library/walls.ae`](../library/walls.ae),
[`library/tunnels.ae`](../library/tunnels.ae), [`library/conduits.ae`](../library/conduits.ae),
[`library/locks.ae`](../library/locks.ae), [`library/culverts.ae`](../library/culverts.ae) and
[`library/weirs.ae`](../library/weirs.ae), which make up [the library](reference.md#the-library) together with the kits. [Copy one](reference.md#copy-a-type), rename it and change it.

The [`bridge`](reference.md#bridges) kind builds from every bridge type, a copy included, and the
[`tunnel`](reference.md#tunnels) kind from every tunnel type. The [`wall`](reference.md#walls) kind
builds from every wall type. One with `holds = water` is built as a [wall that holds
water](reference.md#walls-that-hold-water). The [`lock`](reference.md#locks) kind builds from every
lock type, the [`culvert`](reference.md#culverts) kind from every culvert type and the
[`weir`](reference.md#weirs) kind from every weir type. A [`conduit`](reference.md#conduits) builds
from a tunnel type that [fits one](#conduit-types).

A bridge on a line with bends is built as on a straight one and [passes the same
check](reference.md#arch-truss-and-suspension-bridges) or stops with what does not hold. A guide
that goes along the whole structure follows the line round each bend, and a brace runs straight
between its two ends.

| Bridge | Wall | Tunnel | Conduit | Lock | Culvert | Weir |
| --- | --- | --- | --- | --- | --- | --- |
| `std_piers` | `std_retaining` | `std_bored` | `std_sewer` | `std_lock` | `std_culvert` | `std_weir` |
| `std_bents` | `std_headwall` | `std_covered` | `std_drain` | | | |
| `std_flared` | `std_quay` | | | | | |
| `std_beam` | `std_dam` | | | | | |
| `std_arch` | `std_barrier` | | | | | |
| `std_truss` | | | | | | |
| `std_suspension` | | | | | | |

No member says which family a type belongs to. `std_arch` is a single span because its supports are
fixed at the ends, and `std_piers` is a viaduct because its supports repeat. `std_bored` and
`std_covered` differ only in `method`, which only a tunnel's solver reads, so along one line they
set the same cells.

`std_arch` has a guide, `crown`, that builds nothing and carries the beams from one rib to the
other. It has the rib's height at the quarters, so a copy that changes the height of the rib changes
`crown` with it. `std_arch` and `std_suspension` are [drawn for long
spans](reference.md#arch-truss-and-suspension-bridges).

The names begin with `std_` because the elements of a library share one set of names with each
assembly of a world that adds it. An element with one of these names is `AE2005` `duplicate_name` at
both.

Together they use these names, which a kit for them has to define:

| In the kit | Names |
| --- | --- |
| Roles | `pier`, `footing`, `leg`, `cap`, `beam`, `bearing`, `springing`, `rib`, `chord`, `tower`, `anchorage`, `cable`, `wall`, `band`, `plinth`, `coping`, `lining`, `invert`, `tunnel_rib`, `lamp_light`, `portal`, `floor`, `sill`, `gate` |
| Parts | `shaft_cover`, `rungs` |
| Sections | `lock`, `culvert`, `weir`, `conduit` |
| Braces | `hanger`, `post`, `crossbeam`, `web` |

[`fixture/bay/types.ae`](../fixture/bay/types.ae) holds three more types, which the Engine loads and
checks and which the tests of the layout read: a covered bridge with rafters, a wall with flying
buttresses and a cable-stayed fan. [Writing your own](#writing-your-own) has whole examples with the
structures that use them.

## Writing your own

The five types below are for structures that nobody planned for. Each is in a file of
[`fixture/unplanned`](../fixture/unplanned/) with a bridge that uses it, and `planTest` solves, checks
and plans all five as they are written here, on one stretch of ground. It also solves three of them
again: wider, shorter or on a slant. None needed a change of code.
They are examples and not part of the library. Copy one into a design file of an assembly, and give
it a kit that has the names it uses.

### A covered bridge with rafters

```text
bridge_type covered_rafters {
  max_span = 32
  abutment = pier
  guides = [
    { name = boards side = both across = 1 up = 2 deep = 3 part = boards },
    { name = plate side = both across = 1 up = 5 part = frame },
    { name = ridge up = 9 part = frame },
    # A stringer under each side of the deck.
    { name = stringer side = both across = -1 base = soffit up = -1 part = frame },
    # Builds nothing. The king posts stand on it, level with the tie beams.
    { name = middle up = 5 },
    # Build nothing. The boards of a gable run between them, a row for each height over the tie
    # beam, each a column further in. A brace from the plate that was moved up and in would have to
    # touch the plate still, and these need only reach the rafters.
    { name = gable1 side = both across = -1 up = 6 },
    { name = gable2 side = both across = -2 up = 7 },
    { name = gable3 side = both across = -3 up = 8 }
  ]
  sections = [
    { section = roof follows = ridge }
  ]
  braces = [
    { brace = post from = boards to = plate every = 4 },
    { brace = rafter joint = rafter_joint from = plate to = ridge every = 4 },
    { brace = tie joint = rafter_joint from = plate to = plate to_side = opposite every = 4 },
    { brace = gable joint = rafter_joint from = gable1 to = gable1 to_side = opposite at = 0 },
    { brace = gable joint = rafter_joint from = gable2 to = gable2 to_side = opposite at = 0 },
    { brace = gable joint = rafter_joint from = gable3 to = gable3 to_side = opposite at = 0 },
    { brace = gable joint = rafter_joint from = gable1 to = gable1 to_side = opposite at = 1 },
    { brace = gable joint = rafter_joint from = gable2 to = gable2 to_side = opposite at = 1 },
    { brace = gable joint = rafter_joint from = gable3 to = gable3 to_side = opposite at = 1 },
    { brace = post from = middle to = ridge every = 4 }
  ]
}
```

The walls stand one column outside the deck (`across = 1` on a side), so the road keeps its width.
The rafters are braces from a plate on each side to the ridge in the middle. A brace's `joint` closes
the steps where it runs at a slant to the grid, which the tie beams and the gable boards do on a
slanted line or a bend, so they name one too. The roof is a section of the kit drawn along the `ridge`
guide, since a roof of stairs has a left and a right hand, which [a kit's section](#sections) draws
and a guide does not. That section is as wide as it is drawn, so the type fits a deck 7 wide. The
boards of the gables run between guides that build nothing. A brace whose end is moved away from a
built guide with `from_up` or `from_across` still has to touch that guide, and an end on a guide that
is not built only has to touch some block.

The bridge names a kit of its own,
[`timber`](../fixture/unplanned/data/kits/timber.aekit), since no shipped kit has a roof. A role is
laid as the kit writes it, and `timber` writes its frame logs for a line along x. On a line along z
the grain of the plates, the ridge and the stringers lies crosswise.

### A walled walk with flying buttresses

```text
bridge_type buttressed_walk {
  abutment = wall
  guides = [
    # A corbel course under each edge of the walk.
    { name = corbel side = both up = -1 part = band },
    # A string course in each face of the wall, level with the tops of the piers.
    { name = course side = both across = -1 up = -9 part = band },
    # Builds nothing. The merlons stand on it.
    { name = edge side = both },
    # Builds nothing. The buttresses lean against the wall here.
    { name = high side = right up = -2 }
  ]
  supports = [
    # The wall, counted from each edge of the walk so that its faces stay one column inside them.
    # The two sides overlap on a walk up to 7 wide.
    { part = wall every = 4 long = 9 side = both across = -1 wide = 3 footing = footing },
    { name = pier part = pier every = 8 side = right across = 5 rise = -9 footing = footing },
    # A pinnacle on the outer column of each pier. It is as long as the pier, since a support's
    # thickness decides how many bays fit a length.
    { part = coping every = 8 side = right across = 5 wide = 1 long = 2 rise = -6 }
  ]
  sections = [
    { part = coping follows = edge up = 2 every = 2 }
  ]
  braces = [
    { brace = crossbeam joint = crossbeam_joint from = pier to = high },
    { brace = post joint = crossbeam_joint from = pier to = high from_up = -1 to_up = -1 }
  ]
}
```

This is a bridge type whose deck is the walk on top of a wall. For a wall without a walk there are
[wall types](#wall-types). The wall is a repeated support, 9 long every 4 stations, so that
neighbors overlap and it has no gap at any length from 9 to 400 stations. Supports go down to bearing
column by column, so the wall follows the ground, and the two abutments close its ends. A buttress is
a brace from a support, the pier, to a guide on the face of the wall, and it is as thick along the
line as the pier is long.

The wall, the courses and the buttresses are all counted from the edges of the walk, so the type fits
the widths that `plain_stone` draws, 5, 7 and 9. At 9 the wall is hollow along its middle, under the
walk.

The number of bays that [even spacing](#spacing) fits into a length depends on whether the thing is
an odd or an even number of stations long. Two entries with the same `every` can stand at different
places when one `long` is odd and the other even, which is why the pinnacle is as long as its pier.

### A cable-stayed fan

```text
bridge_type stayed_fan {
  max_span = 128
  abutment = anchorage
  guides = [
    { name = girder side = both across = 1 deep = 2 part = beam },
    { name = under side = both across = 1 base = soffit up = -1 }
  ]
  supports = [
    { name = pylon part = tower at = 1/3 side = both across = 3 long = 3 rise = 6 share_rise = 1/5 footing = footing footing_out = 2 footing_deep = 2 }
  ]
  braces = [
    { brace = hanger joint = hanger_joint from = pylon from_across = -1 to = girder reach = -1/8 },
    { brace = hanger joint = hanger_joint from = pylon from_across = -1 to = girder reach = -3/16 },
    { brace = hanger joint = hanger_joint from = pylon from_across = -1 to = girder reach = -1/4 },
    { brace = hanger joint = hanger_joint from = pylon from_across = -1 to = girder reach = 1/8 },
    { brace = hanger joint = hanger_joint from = pylon from_across = -1 to = girder reach = 1/4 },
    { brace = hanger joint = hanger_joint from = pylon from_across = -1 to = girder reach = 3/8 },
    { brace = hanger joint = hanger_joint from = pylon from_across = -1 to = girder reach = 1/2 },
    { brace = crossbeam joint = crossbeam_joint from = pylon to = pylon to_side = opposite from_up = -1 to_up = -1 },
    { brace = crossbeam joint = crossbeam_joint from = pylon to = pylon to_side = opposite from_up = -2 to_up = -2 },
    { brace = crossbeam joint = crossbeam_joint from = under to = under to_side = opposite every = 6 }
  ]
}
```

The pylon stands a third of the way along, and each cable is a brace from the top of a leg to a
girder, `reach` of the length along from it. A negative `reach` goes back. The legs stand outside the
girders, so that on a straight line a cable never comes over the road. On a bend the cable is still
straight and the road is not, so it can cross over the road, and on a tight one the solve stops at
`roadway_is_clear`.

### A bridge that floats

```text
bridge_type floating_bowstring {
  floating = yes
  abutments = none
  guides = [
    { name = girder side = both across = 1 part = beam },
    { name = arch side = both across = 1 up = 1 share_middle = 1/5 deep = 2 part = rib },
    { name = rail side = both }
  ]
  braces = [
    { brace = hanger from = arch to = girder every = 4 },
    { brace = crossbeam joint = crossbeam_joint from = arch to = arch to_side = opposite every = 8 clear_over_deck = 4 }
  ]
  slots = [
    { name = parapet follows = rail up = 1 }
  ]
}
```

`floating = yes` lets the bridge hang free, and `abutments = none` leaves both ends open. A type needs
no support at all. The plan warns that the blocks are in the air (`AE4091`), which blocks nothing. The
crossbeams set `clear_over_deck`, so that the ones near the ends, where the arches are low, are left
out.

### A broken bridge

```text
bridge_type ruined_arches {
  abutment = wall
  guides = [
    { name = first side = both across = -1 base = soffit up = -8 up_middle = -1 to = 1/4 deep = 2 part = rib },
    { name = stub_near side = both across = -1 base = soffit from = 1/4 to = 3/8 up = -8 up_middle = -3 up_end = -1 deep = 2 part = rib },
    { name = stub_far side = both across = -1 base = soffit from = 5/8 to = 3/4 up = -1 up_middle = -3 up_end = -8 deep = 2 part = rib },
    { name = last side = both across = -1 base = soffit up = -8 up_middle = -1 from = 3/4 deep = 2 part = rib },
    # Builds nothing. The spandrel posts reach up to it.
    { name = under side = both across = -1 base = soffit up = -1 }
  ]
  supports = [
    # Every pier has a leg counted from each edge, so that the legs stand under the ribs on a wider
    # deck too. The two legs overlap on a deck up to 7 wide.
    { part = pier at = 1/4 long = 3 side = both across = -1 wide = 3 footing = footing },
    # The stump of the middle pier stands on rock and stops short of the deck.
    { part = pier at = 1/2 long = 3 side = both across = -1 wide = 3 rise = -7 footing = footing },
    # The far pier ends in the air.
    { part = pier at = 3/4 long = 3 side = both across = -1 wide = 3 bearing = none down = 11 }
  ]
  braces = [
    { brace = post from = first to = under every = 4 },
    { brace = post from = last to = under every = 4 }
  ]
}
```

The gap is not in the type. The bridge says where its deck is gone:

```text
bridge old_crossing {
  path = [[16, 7, 91], [95, 7, 91]]
  width = 5
  gaps = [{ from = 28 to = 50 }]
  type = ruined_arches
}
```

Each pier has a leg counted from each edge of the deck, so that the ribs stand on the legs at the
widths 5, 7 and 9. At 9 the two legs part and leave a slot between them.

`gaps` takes the deck away and nothing else. A guide of the type would be laid across the gap, so this
one stops its arches with `from` and `to`, which are fractions of the length and have to be chosen to
suit the gap. The posts run only along the two arches that are whole. A support that
[ends in the air](#supports) has `bearing = none` and says with `down` how far it reaches, and one
with a `rise` below 0 stops short of the deck.
