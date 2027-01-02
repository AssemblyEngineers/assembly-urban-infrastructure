# Saved formats

A solver works a structure out once and saves the answer. The lowerer turns the saved answer into
forms and decides nothing itself. This document is the contract for the bytes in between.

| File | Where | Format |
| --- | --- | --- |
| The solved file | The structure's `solved` member, `data/solved/<element>.solved` | AEUI, described here |
| The formation | The structure's `formation` member, a second solved member | AEFM, which is Earthworks' |
| The intact ground | This component's own store, `data/stores/urban_infrastructure/<element>/ground.aeground` | AEGS, which is Earthworks' |

The Engine adds an envelope of its own to every solved file. It records the settings of the assembly,
its bounds and its protections, the registry defaults the solver read and what it read of the world,
and refuses the file when they change. AEUI does not repeat any of that.

## AEUI

One solve gives both files, the second through `Solution.others`, so they are always the halves of
one answer, and an editor accepts or refuses them together. Two solvers cannot each give one of
them, since a kind that two solvers list is `ambiguous_solver`. A component whose solver answers for
both declares `authoring-api` 0.2.6 or later in its `component.json`, and an older Engine refuses it.
The extension API level is not raised by this: the lowerer reads the formation as the bytes of a
second solved member and gives them to `Solved.read`. The [test structure](../tests/structure) does
both.

The published Earthworks 0.1.8 reads AEFM versions 1 to 4. Version 3 is for claims, and version 4 for
claims on cells that are cleared or kept open. A bridge claims the cells it fills, those it clears
and those it gives back, so its formation is version 4 where it clears a cell of the ground and
version 3 elsewhere. A tunnel writes version 4 for the cells it keeps open, and reads the openings
of earlier formations when it works out the cover of its last build. A formation without a claim is
version 1, or 2 when it has an opening.

A bridge also keeps the ground it covered, in Earthworks' store format. The store is bound to the
solved file by digest, so the two are accepted, restored and removed together.

One format serves every kind of structure: `bridge`, `tunnel`, `wall`, `culvert`, `conduit`, `lock`,
`weir` and `fixtures`. What differs between them is which sections are empty. So there is one reader,
one writer and one set of examples. A host of another extension, such as a road, writes the name of
its own element kind, and `HostSlots` reads a file of any kind.

`SolvedWriter` in the authoring part writes it and `Solved` in the engine part reads it. The Studio
part reads one section of it, the [drawing section](#drawing-section), and nothing else.
[`tests/formats/aeui-v6.hex`](../tests/formats/aeui-v6.hex) is an example of version 6, the one
described here, and [the last section](#an-example-byte-by-byte) explains each of its bytes.

| Version | What changed | Example |
| --- | --- | --- |
| 1 | The first one | [`aeui-v1.hex`](../tests/formats/aeui-v1.hex) |
| 2 | Each [brace](#line) ends with a flag, and with the four parts of its joints when the flag is 1 | [`aeui-v2.hex`](../tests/formats/aeui-v2.hex) |
| 3 | After the cells comes the list of [carried boxes](#carried-boxes) | [`aeui-v3.hex`](../tests/formats/aeui-v3.hex) |
| 4 | Before the checksum come the [drawing section](#drawing-section) and its length | [`aeui-v4.hex`](../tests/formats/aeui-v4.hex) |
| 5 | After the supports of a [line](#line) come its lanes, and a slot may follow no section | [`aeui-v5.hex`](../tests/formats/aeui-v5.hex) |
| 6 | A [part](#tables) may be of class 6, for the air that water runs through | [`aeui-v6.hex`](../tests/formats/aeui-v6.hex) |

A reader reads versions 5 and 6, which differ only by class 6. A writer writes version 6 when a part
of the file is of that class and version 5 when none is, so a structure without open water has the
bytes that it had before version 6. A file of version 4 or earlier is solved again.

### Encoding

| Type | Bytes |
| --- | --- |
| byte | One, unsigned |
| integer | Four, signed, the highest byte first |
| token | A byte with the length, 1 to 255, then that many characters from `a` to `z`, `0` to `9` and `_ : . / -` |
| name | A token that starts with a letter and holds only letters, digits and `_` |
| digest | 32, a SHA-256 digest that the Engine gives |
| flag | A byte that is 0 or 1 |
| list | An integer with the number of entries, then the entries |

Some integers point into a table that comes earlier in the file, by the place of the entry from 0.
-1 stands for none where a field allows it.

One solution has one encoding:

* Each table holds a value once, in the order the file first points at it, and none that nothing
  points at.
* Lists whose order means nothing are sorted, as said below.
* A solver writes no key that changes nothing, such as a second one without sections before the
  structure. The reader does not look for one. The key at the station after a structure's last is
  written even where no key has sections, though it changes nothing there, and the reader asks for
  it.
* Nothing in the file is a time, a path on disk or a version of anything but the format and the
  solver.

The [carried boxes](#carried-boxes) are the exception. One set of cells can be cut into boxes in
more than one way, and the file holds the boxes the writer was given.

### Limits

| What | Limit |
| --- | --- |
| The file | 16,777,216 bytes |
| x and z | -33,554,432 to 33,554,432, as far as the Engine lays a line that turns |
| World heights | -2,048 to 2,047 |
| Places beside or above the line, or beside what a slot or a brace follows | -4,096 to 4,096 |
| Stations of a line | 1 to 1,048,576 |
| The legs of a line from corner to corner, each measured along x and along z | 1,048,575 together |
| Entries of a table, the strings of the drawing included | 65,536 |
| Properties of a block state | 64 |
| Tracks of the drawing | 16 |
| Marks of the drawing | 65,536 |
| Bands of the drawing | 4,096 |
| Lines of the drawing | 4,096 |
| Positions of a line of the drawing | 2 to 4,096 |
| A clear height in the drawing | 0 to 4,095 |

A solution over the limit of the file, of a table or of the line stops the solve with a message that
says so and what to split. The drawing never stops a solve. Where a list of it would pass its limit,
the writer leaves entries out: of the bands it keeps those with the least room to spare, of the marks
first the supports that were moved or left out, and of the tracks and lines the first in their order.
A line with more positions than a line holds is left out, and so is a band whose road has a name of
more than 255 characters. A drawing that would take the file past its limit is left out whole. A section takes 20 bytes and a cell 20, so a file has room for about
800,000 of them together. A carried box takes 24 and a run of a lane 16, and neither list has a
limit but the file's. The reader refuses a larger file without reading it.

The number of entries in a list is checked against the bytes that are left before any of them is
read, so a damaged file cannot ask for more memory than its size accounts for.

### Header

| Field | Type | Meaning |
| --- | --- | --- |
| magic | 4 bytes | `AEUI` in ASCII |
| version | byte | 6, or 5 in a file without a part of class 6 |
| solver revision | integer, from 1 | Raised when a solver gives another answer to the same question. Nothing is refused for it. It tells a person why two files differ |
| kind | name | The kind of the structure, which its own digest does not cover |
| own digest | digest | The structure's own members, from `Element.digest()` |
| inputs | list | What else the structure was solved from |
| formation | flag | Whether the structure has a formation file |
| formation length | integer | Only with the flag |
| formation checksum | integer | Only with the flag. The CRC-32 of the formation file |

An input is the name of the member that names it, its place in that member's list as an integer (0
for a member that names one thing), and a digest:

| Input | Digest |
| --- | --- |
| The type | `Element.digestOf` of the member `type` |
| The carried element | `Element.digestOf` of `carries` |
| Each crossed element | `Element.digestOf` of `crosses`, at each place |
| Each bridge beside | `Element.digestOf` of `beside`, at each place |
| The kit | `Element.dataFileDigest` of `kit`, the digest of the file's bytes |

A member that the design leaves out has no input, so writing it later makes the file stale. A member
with a default is the exception: `type` and `kit` have the input of what the default names, written
or not. Otherwise an update that changes `std_piers` would leave every bridge that relies on it with
its old solution. The Engine has to know the default to give that digest, so a kind declares it
rather than picking one in its solver.

A kind that names other elements adds them the same way, with no change to the format.

Each kind has one method in the engine part that builds its `SolvedInputs`. Its solver and its
lowerer both call it, so they cannot disagree about which inputs count or in what order.

### When a file is refused

| What the reader finds | What it answers |
| --- | --- |
| Another kind, another digest, or an input added, left out or in another place | `stale_solution`, which the Engine reports as a solution that has to be solved again |
| A formation file that is not the one of this solve, or is missing, or is there when none belongs | `stale_solution` |
| Bytes that are no file of this version: another magic or version, a wrong checksum, or a file over the limit | `stale_solution` |
| A file with the right checksum that breaks this document, the drawing section included | `Saved solution is damaged`, with the field and the byte, and that the file has to be deleted |
| A whole file with a part of a class for which the reading kind gives no role | A sentence naming the class. The lowerer gives its number, and the host reader gives its name and says the caller gives no role for it |

The Engine runs no solver, on any element of the assembly, while a lowerer refuses in words of its
own.
Only `stale_solution` lets a solve run and replace the file. The last two rows are the exceptions
on purpose: a merge or a cut gives a wrong checksum, so only a defect in a component leads to them,
and a silent solve would hide it.

The checksum is compared first and the inputs next. Everything after them is checked before any of it
is used. A reader never fails in another way: an exception in a lowerer would stop the plan of the
whole assembly and not only of this structure.

The solved file and the formation are two halves of one answer. The checksum of the formation keeps
somebody who restores only one of them from planning a bridge over ground that was shaped for
another. The intact ground names the digest of its solved file in its own format.

### Tables

| Table | Entry |
| --- | --- |
| names | A name. Sections, slots, braces and supports point here |
| block states | A token with the block's id, then a list of properties, each a token with its name and one with its value, in the order of their names |
| parts | A byte with the spatial class, a token with the tag, and the place of its block state |

| Class | Spatial class | Used for |
| --- | --- | --- |
| 0 | body | Piers, legs, footings, caps, beams, ribs, braces, linings and walls |
| 1 | surface | The top of a deck the structure builds itself |
| 2 | edge | Its parapets and curbs |
| 3 | overlay | Markings |
| 4 | fixture | The parts and links of a [fixtures](reference.md#fixtures) element. A light that a structure's type sets into it is of class 0 |
| 5 | earth, yielding | Ground that a moved structure gives back |
| 6 | envelope | Air that water is meant to run through: the chamber and the gate openings of an open [lock](reference.md#locks), and the cells over the crest and the fall of a [weir](reference.md#weirs). Only in a file of version 6 |

The roles themselves are not in the file. The lowerer gives the reader those its kind uses, at most
one for each class, in any order, and each is taken for the class it was declared with. A file with a
part of a class that has no role is refused. The role of class 6 is declared with `running_water`,
so a cell that sets air under it is in place while it holds air or flowing water. Source water,
water without a level and a solid block there are changes. A support's cap has its support's tag followed by
`c`, which the [check](reference.md#check) reads. Tags order the parts of one class, as
[structure types](types.md#what-reaches-the-lowerer) says.

A component that reads a host with `HostSlots.read(file, callerRoles)` gives its own roles for the
parts of the sweep and for the individual cells in `forms()`. The one-argument reader uses
`StructureRoles.ALL`. Both readers give the positions of individual open water cells in
`waterway()` and leave those parts out of the forms. The caller needs an envelope role only if
a section or brace of the sweep uses it, including a joint. Two roles of one class are an error.

The blocks are in the file, so the lowerer reads no kit. It compares the digest of the kit's bytes,
which are then known to be the ones the solver took the blocks from. A block that needs block entity
data cannot be saved.

### Line

A flag says whether the structure has a line. The kinds that only set cells of their own have none,
and nor does a structure that is [taken out](reference.md#taking-a-structure-out), whose file holds
only the cells that are given back. With the flag come these fields:

| Field | Type | Meaning |
| --- | --- | --- |
| height | integer | The world height that everything on the line is measured from |
| corners | list, from 2 | x, z and the radius of the arc there, as integers. The first and the last radius are 0 |
| stations | integer | The number of stations, as the Engine's `Path` counts the cells of the line |
| first, last | 2 integers | The structure's first and last station |
| keys | list, from 1 | See below |
| slots | list | See below |
| braces | list | See below |
| supports | list | See below |
| lanes | flag, then a list with the flag | See below |

The line is always walked, one face at a time, and lies at one height. Slopes are in the keys.

The line of a structure that carries another element is the whole line of that element, with its
corners and radii, however short the structure is. Between two cells of a slanted line there is more
than one way to step, and a line of its own from the first cell of a bridge to the last would leave
the road's in between. It could not begin inside a curve either. A structure on a path of its own
covers its whole line, so its first station is 0 and its last is the last of the line.

Every station in the file counts from the start of the line, and not from the structure's first
station as those in [structure types](types.md#words) do. The first station is the difference.

A key is a station and a list of sections. The stations go up from key to key. A place given as a
fraction of the structure is resolved by the solver, whose rounding is part of the answer. A section
is five integers: the column across the line, its lowest and its highest cell above the line, its
part, and its name or -1.

A key with sections lies on the structure. The Engine lays the first key from the start of the line
and the last one to its end, so where the structure leaves a stretch of its line free, a key without
sections says so:

* Before it, there is one at station 0.
* After it, there is one at the station after its last.

A line may have no key with sections at all. A structure that covers its whole line then has only the
key at station 0. So a road that lost its whole width to a crossing still has its line, its slots and
its lanes, and the lowerer lays nothing along it.

A slot is five integers: its name, the column across, the height above, the spacing, and the section
it follows, or -1. No two slots have one name. A slot names the section it follows whenever one of
the keys has that section, and a section that it names is one that a key has. -1 says that no key has
a section for the slot to follow: the host lays its blocks there cell by cell and works the places
out itself, or the slot has no place left. Either way the slot keeps its name in the file and has a
list of points, which is empty when it has no place left. So a `fixtures` element can say that the
slot has no places, where a name that the file lacks is a mistake in the design. The lowerer passes
a slot without a section over. The reader does not check that there was no section to name.

Then comes a list of the slot's points along the line, each with its station, then x, z and y, as
integers, and the way the line runs there as a byte: 0 north, 1 east, 2 south, 3 west. Each station
is one that the spacing divides. The points of a slot that follows a section are those the Engine
gives the slot, one at each such station that has the section. A structure with a leg turned from its
line is the exception. Its file has every place of the slot, and the Engine's slot, which stands one
distance from the cells it follows, has those of them that it can give. The points of a slot that
follows none are the host's own. The solver saves them so that a `fixtures` element can use them
without laying the line again. The lowerer does not need them, and neither the writer nor the reader
lays the line to check them.

A brace is an end, another end, three integers for the step, the spacing and the first station,
the parts for a flat, a gentle, a diagonal and a steep line, and a flag for its joints. With the
flag come four more parts, which close a flat, a gentle, a diagonal and a steep line. An end is the
name of a section that one of the keys has, and how far across and up from it, as integers.

Joints are the Engine's. Where two blocks of a line in a row meet at an edge or a corner alone, it
lays a joint in each block of a walk between them, and a joint gives way to every other block of the
sweep. The reader hands the parts over and works out no block of them.

The Engine lays every section's column along the whole line, whatever stretch its keys give it, and
refuses the structure when one cannot be laid beside a bend. So a pier leg 7 to the right of a road
can be refused for a bend that the bridge does not reach. The writer asks the same of each column
and stops the solve with the column and the bend. The road or the width of the structure has to
change then.

The Engine's `Section`, `Slot` and `Brace` say what these numbers do. The order of keys, sections,
slots and braces is the order the Engine gets them in, which counts when two of them meet in a cell.

A support says what became of one entry of the type's `supports` at one place. A support with a leg on
each side has one for each leg, also for a leg that was left out. The reader does not check that.
Nothing is built from a support: the review and the plan's report use it.

| Field | Type | Meaning |
| --- | --- | --- |
| entry | integer | Its place among the `supports` of the type, from 0 |
| part | integer | The name of the role its column is built of |
| planned | integer | The station the type wants its middle at |
| side | byte | 0 under the line, 1 to its left, 2 to its right |
| outcome | byte | 0 it stands there, 1 it was moved, 2 it was left out |
| reason | token | Only when it was moved or left out: why, such as `no_bearing` |
| extent | 6 integers | Only when it stands: the first and last station, the leftmost and rightmost column, and the world heights of its lowest and highest block, a footing and a cap included |

They are sorted by entry, then by planned station, then by side, and no two agree in all three. The
reason is a word and not a number, so a new one needs no new version. A reader shows one it does not
know as it is.

The lanes are the columns that traffic drives on. A host whose width is more than its lanes, such as
a street with sidewalks or a median, saves them so that lamps and signs know which columns to keep
clear and which way to face. The three cases differ:

| Flag | List | Meaning |
| --- | --- | --- |
| 0 | None | The host says nothing. Beside its line the whole `width` about it is roadway, and at its slots the deck that the file lays, or the carried boxes where it has any |
| 1 | Empty | The host has no lanes, such as a towpath |
| 1 | Not empty | These columns are the lanes, and no other column of the host is |

An entry is a run of columns beside each other along x that have one height:

| Field | Type | Meaning |
| --- | --- | --- |
| z | integer | The row |
| first x, last x | 2 integers | The first and the last column, both of the run. The last is not lower than the first |
| y | integer | The world height of the block that is driven on |

They are world columns and not places across the line, because places across it miss columns or name
one twice beside a bend and on a slant, and a taper or a crossing takes single columns. The runs are
sorted by z and then by the first x. No column is in two runs, and two runs of one row that touch have
different heights, so one set of columns has one encoding. Each value has the range of its axis in the
[limits](#limits), and the list has no limit but the file's.

A column so has one height. A host that passes over itself at another height has two in a column and
can't save its lanes, so it says nothing of them, with the flag 0, and its whole width is roadway.

A column belongs to the station nearest to it in plan, the earlier one when two are as near, as for
the [carried boxes](#carried-boxes). So the file names no station here, and neither a name nor a
direction of travel: a median is where the columns between two lanes are missing, and a lamp faces
the sides on which it finds lanes. The reader checks the rules above and lays no line, so it doesn't
notice a lane outside the host's deck. The lowerer lays nothing from the lanes.

Only what stands beside or over traffic reads the lanes. A bridge that names the host in `crosses`
keeps the host's whole width free, since a pier on a sidewalk is in somebody's way too, and `carries`
takes the whole deck.

### Cells

After the line comes a list of the cells that the structure sets or clears one by one, apart from what
lies along its line. Every structure has the list, with a line or without.

| Field | Type | Meaning |
| --- | --- | --- |
| x, z, y | 3 integers | The cell |
| expected | integer | The block state the solver found there, or -1 when the cell may hold anything |
| part | integer | What the cell is given, or -1 to clear it |

At least one of the last two is not -1. The cells are sorted by x, then z, then y, and none comes
twice, so no cell can be both cleared and set.

| Use | Expected | Part |
| --- | --- | --- |
| A tree, or the natural blocks in a tunnel's clear space, removed | The block | -1 |
| Air that water runs through, whether or not the cell was air before | The block, or -1 | Air, of class 6 |
| Ground given back where a pier stood | The pier's block | The recorded ground, of class 5 |
| Air given back where a pier stood | The pier's block | -1 |
| A part at a slot, or the shaft of a conduit | The block, or -1 | The part |
| A part of a structure that no section lays: beside a block it gave up, such as a lining or an edge beam along a host's deck, or closing a tunnel's clear space | -1 | The part |
| A block of a brace line that no `Brace` lays, since a host's deck took what one of its ends is placed from or takes some of the line's blocks, or since a joint of the line would take a block that the file saves or a block of the host's deck | -1 | The part |
| A joint of such a line | -1 | The part of the joint |
| A block that joins a loose end of a brace line beside a host's deck | -1 | The part that the line has at that end |

The file keeps the whole block state it expects. The Engine's guards compare the block's id only.
The lowerer returns a cell that expects a block as a `Form.Removal` over it where the cell has no part,
and as a `Form.GuardedSolid` where it has one, so a plan never overwrites a block that the solve did
not see. A part of class 6 is the exception: it is a plain cell whatever it expects, like the blocks
that the structure builds. Once the structure is built the cell no longer holds what the solve saw,
and a guard would skip it, which leaves the water there to no element. A change of the world between
the solve and the plan is still caught by the Engine, which refuses a file whose reads have changed.

### Carried boxes

After the cells comes a list of the boxes in which the structure holds up the element it carries.
The lowerer returns one `Form.Carrier` for each, with the name that the member `carries` gives. The
list is empty for a structure on a path of its own, and a file with an entry and no input of the
member `carries` breaks the format.

| Field | Type | Meaning |
| --- | --- | --- |
| lowest | 3 integers | x, z and y of the box's lowest cell |
| highest | 3 integers | x, z and y of its highest cell, none of which is lower than in `lowest` |

Both ends belong to the box. The boxes are sorted by `lowest`, as x, then z, then y, and then by
`highest` in the same order, and no box comes twice. Each value has the range of its axis in the
[limits](#limits). A reader does not ask that two boxes share no cell.

A solver takes the boxes from the columns of the host's deck along the structure's stretch, so a
structure claims the host's own cells whether or not it builds beside them. The columns are those
under the deck of the host's whole line, the band that Earthworks' `Line.cells` gives for the host's
`width`. Each belongs to the station nearest to it in plan, the earlier one when two are as near, and
has that station's height. A box holds columns of the stretch at their heights and as deep as the
deck, and no column of a station outside the stretch. `TypeLayout.carried` merges columns in a row
along x, then rows of one extent beside each other along z. The writer only sorts the boxes it is
given, and the reader takes any that keep the rules above.

### Drawing section

What Studio draws over the world and in the profile: where the structure's stations are, heights
along them, its supports, what it passes over and the lines an earthwork works from. Nothing is built
from it. The lowerer checks its length and form, so that a damaged file is refused as any other, and
lays nothing from it. It is the last thing in the file before the checksum:

| Field | Type | Meaning |
| --- | --- | --- |
| section | the bytes below | Nothing when the structure has nothing to draw |
| length | integer, from 0 | The number of bytes of the section |

The length comes last so that a reader can find the section from the end of the file without reading
what is before it. A section that holds nothing has length 0 and no bytes: one whose lists are all
empty is refused.

| Field | Type | Meaning |
| --- | --- | --- |
| strings | list of tokens | The section's own table. Every kind, reason and name below is a place in it |
| first station | integer | The structure's first station, 0 without stations |
| stations | list | x and z of each station of the structure, in the order of the walk, as integers |
| tracks | list of entries | Heights along the stations |
| marks | list of entries | Things that stand at one place, such as a support |
| bands | list of entries | Things that run below some of the stations, such as a road |
| lines | list of entries | Lines in the world |

The strings are the section's own, so that it can be read by itself. A writer puts each in once, in
the order the section first points at it, and none that nothing points at. A reader refuses one that
comes twice. It does not check the other two rules, since it cannot tell what an entry of a kind it
does not know points at.

The stations are those of the structure and count from the start of the line, as every station in the
file does: entry `i` is station `first station + i`. A structure with a line and a drawing has each
of its stations here. One without a line has none, and then no tracks and no bands.

An entry of a track, mark, band or line is:

| Field | Type | Meaning |
| --- | --- | --- |
| kind | integer | The place of its kind in the strings |
| length | integer | The number of bytes of the body |
| body | | As said below for each list |

A reader skips an entry of a kind that it does not know by its length. So a kind of structure adds
kinds of its own without a new layout, and a new kind is not a change of the format. The body of a
known kind has exactly the fields below. Tracks alone have one body for every kind, which a reader
checks whatever the kind.

A writer sorts the tracks by kind, the marks by kind, station, planned station and side, the bands by
kind, first station, last station and name, and the lines by kind and then position by position. A
reader checks that no two tracks have one kind, and no other order.

#### Tracks

The body is one height for each station, as integers, each the world height of a block, or
-2,147,483,648 for not known. So its length is four times the number of stations.

| Kind | The height at a station |
| --- | --- |
| `deck_top` | The top block of the deck under the middle of the line |
| `soffit` | The lowest block of the deck there |
| `ground` | The highest rock or soil block in the column of the station, from the deck down. Where the ground reaches the deck's top or rises over it, the deck's top. A cell of a carried deck that the host claims to hold is no ground here either, so under such a deck the height stays below those cells. Not known where the solver found none down to the bottom of the box it declares |

A station with no deck has not known for `deck_top` and `soffit`.

A tunnel and a conduit have these instead. All are not known at a station that the solve has no
least cover for, and `clear_bottom` and `clear_top` at a station with no clear block.

| Kind | The height at a station |
| --- | --- |
| `roof` | The highest block of the lining in the column with the least ground over it |
| `cover` | `roof` and the blocks of ground that count as cover over it. It is `roof` where there is none, and lies below the surface where a cave over the lining leaves blocks out of the count |
| `cover_needed` | `roof` and the least cover, which `min_cover` or the type gives. A station whose `cover` is not over this has no block to spare |
| `clear_bottom` | The lowest block of the clear space |
| `clear_top` | The highest one |

A wall has these. The ground is the height at which the wall asks an earthwork to hold the columns
one out from its face at the station, or one behind its back, the highest of them where the station
has more than one. It is unknown where the wall holds none of them, as in front of a wall whose top
is set from its line. The ground that the world has there now is not drawn, because it can change
with nothing in the wall changing.

| Kind | The height at a station |
| --- | --- |
| `wall_top` | The highest block of the wall, the coping included |
| `footing` | The lowest block that the wall's own columns have at the station, its footing included |
| `ground_front` | The ground in front of the wall |
| `ground_back` | The ground behind it |

A culvert, a lock and a weir have these.

| Kind | The height at a station |
| --- | --- |
| `invert` | The highest block of the floor or sill. A weir has it only where it lays blocks under water on the line |
| `water` | The water block at the top. A lock gives each gate's row the level of the water on its side and every other row the level of its chamber. A weir gives the highest cell that its water may be in, and where it lays none, the level of the water on that side of the crest |

#### Marks

The one kind is `support`, one mark for each [support](#line) of the line, so one for each leg.

| Field | Type | Meaning |
| --- | --- | --- |
| station | integer | The planned one when it stands there or was left out. For one that was moved, the planned one and the move, as the solve's summary names it |
| planned station | integer | The station the type wants its middle at |
| x, z | 2 integers | The column in the middle of the leg, or of where it was wanted |
| side | byte | 0 under the line, 1 to its left, 2 to its right |
| outcome | byte | 0 it stands there, 1 it was moved, 2 it was left out |
| reason | integer | The place of the reason in the strings, or -1 for one that stands where it was wanted |
| lowest, highest | 2 integers | Only when it stands: the world heights of its lowest and highest block, a footing and a cap included |

Both stations are stations of the structure.

#### Bands

The kinds are `road`, a roadway of an element that `crosses` names, and `water`. A road or water that
the structure passes twice has a band for each time. The columns that have it below are grouped first:
two columns are of one group when they touch, at a side or a corner, and their stations are no
further apart than the deck is wide. Groups of one road or of the water whose stations overlap or
follow on each other are one time, so a road between two crossbeams has one band. The band runs from
the first station of its groups to the last and gives the least room among them. Groups with a
station between them stay apart. A station in a gap has no band over it: a column that belongs to
such a station counts for none, and what is below on the two sides of a gap is never one group or one
time.

| Field | Type | Meaning |
| --- | --- | --- |
| name | integer | The place in the strings of the element's name, or -1 for water, which has none |
| first station, last station | 2 integers | The stations it lies under, both of the structure |
| surface | integer | The world height of its surface block, in the column where the clear height is least, and of two columns with as little, the higher one |
| clear height asked | integer | `clear_over_road` or `clear_over_water` when the structure was solved |
| clear height found | integer | The least number of blocks that are clear over a surface in one column. Over a road it is up to the lowest block of the structure, whatever that block is part of, or of the deck that it carries. Over water it is up to the lowest block of the deck or of what hangs from it, or to the end of a support that ends in the air. Other supports, caps and abutments do not count. Both are what the check of the clear height holds the structure to |

Studio draws a band as short when the height found is below the one asked. It takes the one asked
from the design as it is now where the design writes it, and from here where not.
A solve may refuse a clear height that the drawing shows as free, because supports are placed
before the cells are known.

#### Lines

A body is a list of positions, each x, z and y as integers, which Studio joins with straight
segments. x and z reach one past the range of a block, and y from -2,048 to 2,048.

The positions of `face`, `opening` and `protection` are corners of blocks.

| Kind | The line |
| --- | --- |
| `face` | Where an earthwork that fits the structure slopes away from it: a side that the [formation](#aeui) faces, at the top of the block it holds. A straight run of sides is one line of two positions. Of a bridge these are the sides of the abutments toward the span. Of another kind, a side that both of two columns held at one height have is left out, since nothing slopes from between them |
| `opening` | A box that the earthwork keeps empty of ground: two opposite corners of it. The boxes cover the openings of the formation and its claims that are kept open |
| `protection` | The box of the protection around a bore: two opposite corners of it |

The positions of the other kinds are blocks, and Studio draws through the middle of each. Each line
is upright, from a lower block to a higher one of one column.

| Kind | The line |
| --- | --- |
| `portal` | A portal of a tunnel, at the station it stands at, from the line's block to the roof |
| `rib` | A rib of a tunnel or conduit, at the station in its middle |
| `shaft` | A shaft of a conduit, in its middle column, from the floor to the highest block it keeps clear |
| `junction` | A stretch where a conduit's passage is open to another's, at the station in its middle |
| `fixture` | A part of fixtures, in the column of its place, from the lowest block of the part to the highest. A part of one block in height gives that block twice. A place that was skipped has none |

Where a structure has more lines than a list holds, `fixture` lines are left out first, then `rib`,
`opening`, `face`, `junction`, `shaft`, `portal` and `protection`.

#### What Studio reads

The Studio part reads a solved file that may be stale, since it draws the last solve of a structure
that was changed. It takes the Engine's envelope off, and then:

1. Checks the magic `AEUI`, the version and the checksum.
2. Reads the length from the eight bytes before the end, and the section before it.
3. Checks the section as the lowerer does, except what needs the line: that the stations are those of
   the line.

For the Inspector it also reads, from the start of the file, the digest of the input `kit`, the
line's first and last station, what became of each support and which stations have a cap. It knows
a cap's sections by their part's tag: `t`, then 600 less the support's entry, then `c`, with `x`
after it in the key of an odd station. A support whose legs the ground takes is saved as left out,
and the cap is what shows that it stands. Studio passes the rest of the header, the tables and the
line, and reads no cell or carried box. The drawing of fixtures has only the parts that
stand, so their places and runs that were left out are told from the support records, which give a
station and no position.

It checks no digest, and whether the solve is stale comes from Studio's API. Of the inputs it
compares only the kit's digest, with the SHA-256 of the kit file's bytes, to say that the kit is
what changed. The other digests are of what the Engine read of an element, which Studio's API does
not give. A file that fails any of this draws nothing and lists nothing.

### Checksum

The last four bytes are the CRC-32 of every byte before them, as `java.util.zip.CRC32` gives it.

## Changing the format

A change of any byte that this document fixes is a new version. It needs:

1. The new version in this document, beside what it changes.
2. A file `tests/formats/aeui-v<version>.hex`, with the older ones left as they are.
3. `Solved.VERSION` raised.

`SolvedFormatTest` fails when the writer's bytes are no longer those of the example of its version,
when a version has no example and when the table below does not match the example. No component has
been released with this format, so nothing reads an older version yet. Once one has, a reader has to
keep reading the versions that were released.

These are not changes of the format: a new kind, a member that adds an input, a reason, a tag, and a
name.

## An example, byte by byte

[`tests/formats/aeui-v6.hex`](../tests/formats/aeui-v6.hex) is a bridge under the middle of a road
that turns three times. It covers stations 4 to 34 of the road's 37, and has two supports in their
place, one moved and one left out on both sides, two slots of which the second has no place left, two
braces of which the second has joints, three runs of lanes, two of them in one row with a gap, a
formation, five cells and three carried boxes. It uses each spatial class and each facing. Its
drawing has three tracks, a mark for each support, a road, water and two face lines. Its digests, its
boxes, its lanes, its open water and what it draws are not real ones: a bridge saves no lanes of its
own and lets no water through.
The bytes are on the left, in order and complete.

```text
41455549                                      magic, AEUI
06                                            version: 6
00000003                                      solver revision: 3
06 627269646765                               kind: 6 characters, bridge
1111111111111111111111111111111111111111111111111111111111111111  digest of the structure's own members
00000005                                      inputs: 5
04 74797065                                   member: 4 characters, type
00000000                                      index in the member's list: 0
2222222222222222222222222222222222222222222222222222222222222222  digest of what it names
07 63617272696573                             member: 7 characters, carries
00000000                                      index in the member's list: 0
3333333333333333333333333333333333333333333333333333333333333333  digest of what it names
07 63726f73736573                             member: 7 characters, crosses
00000000                                      index in the member's list: 0
4444444444444444444444444444444444444444444444444444444444444444  digest of what it names
07 63726f73736573                             member: 7 characters, crosses
00000001                                      index in the member's list: 1
5555555555555555555555555555555555555555555555555555555555555555  digest of what it names
03 6b6974                                     member: 3 characters, kit
00000000                                      index in the member's list: 0
6666666666666666666666666666666666666666666666666666666666666666  digest of what it names
01                                            formation, 1 for yes: 1
00000009                                      its length: 9
e7e0bf22                                      its CRC-32
00000006                                      names: 6
05 63686f7264                                 name 0: 5 characters, chord
07 7261696c696e67                             name 1: 7 characters, railing
05 6c616d7073                                 name 2: 5 characters, lamps
05 7369676e73                                 name 3: 5 characters, signs
04 70696572                                   name 4: 4 characters, pier
05 746f776572                                 name 5: 5 characters, tower
00000007                                      block states: 7
16 6d696e6563726166743a73746f6e655f627269636b73  block 0: 22 characters, minecraft:stone_bricks
00000000                                      properties: 0
0f 6d696e6563726166743a73746f6e65             block 1: 15 characters, minecraft:stone
00000000                                      properties: 0
16 6d696e6563726166743a77686974655f636172706574  block 2: 22 characters, minecraft:white_carpet
00000000                                      properties: 0
1c 6d696e6563726166743a73746f6e655f627269636b5f737461697273  block 3: 28 characters, minecraft:stone_brick_stairs
00000002                                      properties: 2
06 666163696e67                               property: 6 characters, facing
05 6e6f727468                                 value: 5 characters, north
04 68616c66                                   property: 4 characters, half
03 746f70                                     value: 3 characters, top
11 6d696e6563726166743a6c616e7465726e         block 4: 17 characters, minecraft:lantern
00000000                                      properties: 0
0d 6d696e6563726166743a616972                 block 5: 13 characters, minecraft:air
00000000                                      properties: 0
14 6d696e6563726166743a6f616b5f6c6561766573   block 6: 20 characters, minecraft:oak_leaves
00000001                                      properties: 1
0a 70657273697374656e74                       property: 10 characters, persistent
05 66616c7365                                 value: 5 characters, false
00000007                                      parts: 7
00                                            part 0, spatial class: 0, body
02 6230                                       tag: 2 characters, b0
00000000                                      its block state: 0
01                                            part 1, spatial class: 1, surface
02 6131                                       tag: 2 characters, a1
00000001                                      its block state: 1
03                                            part 2, spatial class: 3, overlay
02 6430                                       tag: 2 characters, d0
00000002                                      its block state: 2
02                                            part 3, spatial class: 2, edge
02 6330                                       tag: 2 characters, c0
00000003                                      its block state: 3
04                                            part 4, spatial class: 4, fixture
02 6530                                       tag: 2 characters, e0
00000004                                      its block state: 4
05                                            part 5, spatial class: 5, earth
02 6130                                       tag: 2 characters, a0
00000001                                      its block state: 1
06                                            part 6, spatial class: 6, envelope
05 7761746572                                 tag: 5 characters, water
00000005                                      its block state: 5
01                                            line, 1 for yes: 1
00000046                                      height of the line: 70
00000005                                      corners: 5
00000064 ffffffec 00000000                    corner 0, x, z, radius: 100, -20, 0
00000070 ffffffec 00000002                    corner 1, x, z, radius: 112, -20, 2
00000070 fffffff6 00000000                    corner 2, x, z, radius: 112, -10, 0
00000068 fffffff6 00000000                    corner 3, x, z, radius: 104, -10, 0
00000068 fffffff0 00000000                    corner 4, x, z, radius: 104, -16, 0
00000025                                      stations of the line: 37
00000004                                      first station of the structure: 4
00000022                                      last station of the structure: 34
00000004                                      keys: 4
00000000                                      key 0, station: 0
00000000                                      sections: 0
00000004                                      key 1, station: 4
00000005                                      sections: 5
00000000 fffffffe ffffffff 00000000 00000000  across, up, to up, part, name: 0, -2, -1, 0, 0
00000000 00000000 00000000 00000001 ffffffff  across, up, to up, part, name: 0, 0, 0, 1, -1
00000000 00000001 00000001 00000002 ffffffff  across, up, to up, part, name: 0, 1, 1, 2, -1
fffffffe 00000001 00000001 00000003 00000001  across, up, to up, part, name: -2, 1, 1, 3, 1
00000002 00000001 00000001 00000003 ffffffff  across, up, to up, part, name: 2, 1, 1, 3, -1
00000021                                      key 2, station: 33
00000002                                      sections: 2
00000000 fffffffe ffffffff 00000000 00000000  across, up, to up, part, name: 0, -2, -1, 0, 0
00000000 00000000 00000000 00000001 ffffffff  across, up, to up, part, name: 0, 0, 0, 1, -1
00000023                                      key 3, station: 35
00000000                                      sections: 0
00000002                                      slots: 2
00000002 00000000 00000001 00000008 00000001  slot 0, name, across, up, every, follows: 2, 0, 1, 8, 1
00000004                                      points: 4
00000008 0000006c ffffffea 00000048           station, x, z, y: 8, 108, -22, 72
01                                            facing: 1, east
00000010 00000072 fffffff0 00000048           station, x, z, y: 16, 114, -16, 72
02                                            facing: 2, south
00000018 0000006e fffffff8 00000048           station, x, z, y: 24, 110, -8, 72
03                                            facing: 3, west
00000020 00000066 fffffff4 00000048           station, x, z, y: 32, 102, -12, 72
00                                            facing: 0, north
00000003 00000000 00000001 00000008 ffffffff  slot 1, name, across, up, every, follows: 3, 0, 1, 8, -1
00000000                                      points: 0
00000002                                      braces: 2
00000000 00000000 00000000                    from, name, across, up: 0, 0, 0
00000001 00000000 ffffffff                    to, name, across, up: 1, 0, -1
fffffffd 00000004 00000007                    step, every, start: -3, 4, 7
00000000 00000003 00000001 00000000           parts flat, gentle, diagonal, steep: 0, 3, 1, 0
00                                            joints, 1 for yes: 0
00000001 fffffffe 00000000                    from, name, across, up: 1, -2, 0
00000000 00000000 00000003                    to, name, across, up: 0, 0, 3
00000000 00000008 00000006                    step, every, start: 0, 8, 6
00000000 00000000 00000000 00000000           parts flat, gentle, diagonal, steep: 0, 0, 0, 0
01                                            joints, 1 for yes: 1
00000001 00000003 00000003 00000000           joints flat, gentle, diagonal, steep: 1, 3, 3, 0
00000005                                      supports: 5
00000000 00000004 0000000a                    support 0, entry, part, planned station: 0, 4, 10
01                                            side: 1, left
00                                            outcome: 0, placed
0000000a 0000000b fffffffd fffffffe 0000003c 00000043  stations from, to, columns from, to, base, top: 10, 11, -3, -2, 60, 67
00000000 00000004 0000000a                    support 1, entry, part, planned station: 0, 4, 10
02                                            side: 2, right
01                                            outcome: 1, moved
0a 6e6f5f62656172696e67                       reason: 10 characters, no_bearing
00000009 0000000a 00000002 00000003 0000003a 00000043  stations from, to, columns from, to, base, top: 9, 10, 2, 3, 58, 67
00000000 00000004 00000016                    support 2, entry, part, planned station: 0, 4, 22
01                                            side: 1, left
02                                            outcome: 2, left out
09 6f7665725f726f6164                         reason: 9 characters, over_road
00000000 00000004 00000016                    support 3, entry, part, planned station: 0, 4, 22
02                                            side: 2, right
02                                            outcome: 2, left out
09 6f7665725f726f6164                         reason: 9 characters, over_road
00000001 00000005 00000006                    support 4, entry, part, planned station: 1, 5, 6
00                                            side: 0, center
00                                            outcome: 0, placed
00000005 00000007 ffffffff 00000001 0000003b 0000005a  stations from, to, columns from, to, base, top: 5, 7, -1, 1, 59, 90
01                                            lanes, 1 for yes: 1
00000003                                      lanes: 3
ffffffeb 00000065 0000006f 00000046           lane 0, z, first x, last x, y: -21, 101, 111, 70
ffffffed 00000065 00000069 00000046           lane 1, z, first x, last x, y: -19, 101, 105, 70
ffffffed 0000006b 0000006f 00000046           lane 2, z, first x, last x, y: -19, 107, 111, 70
00000005                                      cells: 5
00000065 ffffffe9 00000045 ffffffff 00000004  cell 0, x, z, y, expected, part: 101, -23, 69, -1, 4
00000067 ffffffec 00000042 00000006 ffffffff  cell 1, x, z, y, expected, part: 103, -20, 66, 6, -1
00000067 ffffffed 0000003c 00000000 ffffffff  cell 2, x, z, y, expected, part: 103, -19, 60, 0, -1
00000067 ffffffed 0000003d 00000000 00000005  cell 3, x, z, y, expected, part: 103, -19, 61, 0, 5
00000069 ffffffed 0000003e ffffffff 00000006  cell 4, x, z, y, expected, part: 105, -19, 62, -1, 6
00000003                                      carried boxes: 3
00000068 ffffffeb 00000046 00000070 ffffffed 00000046  box 0, lowest x, z, y, highest x, z, y: 104, -21, 70, 112, -19, 70
00000068 fffffff5 00000046 00000068 fffffff7 00000046  box 1, lowest x, z, y, highest x, z, y: 104, -11, 70, 104, -9, 70
0000006f ffffffee 00000046 00000071 fffffff4 00000046  box 2, lowest x, z, y, highest x, z, y: 111, -18, 70, 113, -12, 70
0000000a                                        strings of the drawing: 10
086465636b5f746f70                              string 0: 8 characters, deck_top
0667726f756e64                                  string 1: 6 characters, ground
06736f66666974                                  string 2: 6 characters, soffit
07737570706f7274                                string 3: 7 characters, support
0a6e6f5f62656172696e67                          string 4: 10 characters, no_bearing
096f7665725f726f6164                            string 5: 9 characters, over_road
04726f6164                                      string 6: 4 characters, road
046c616e65                                      string 7: 4 characters, lane
057761746572                                    string 8: 5 characters, water
0466616365                                      string 9: 4 characters, face
00000004                                        first station: 4
0000001f                                        stations: 31
00000068 ffffffec 00000069 ffffffec 0000006a ffffffec 0000006b ffffffec  stations 4 to 7, x, z: 104, -20; 105, -20; 106, -20; 107, -20
0000006c ffffffec 0000006d ffffffec 0000006e ffffffec 0000006f ffffffec  stations 8 to 11, x, z: 108, -20; 109, -20; 110, -20; 111, -20
0000006f ffffffed 00000070 ffffffed 00000070 ffffffee 00000070 ffffffef  stations 12 to 15, x, z: 111, -19; 112, -19; 112, -18; 112, -17
00000070 fffffff0 00000070 fffffff1 00000070 fffffff2 00000070 fffffff3  stations 16 to 19, x, z: 112, -16; 112, -15; 112, -14; 112, -13
00000070 fffffff4 00000070 fffffff5 00000070 fffffff6 0000006f fffffff6  stations 20 to 23, x, z: 112, -12; 112, -11; 112, -10; 111, -10
0000006e fffffff6 0000006d fffffff6 0000006c fffffff6 0000006b fffffff6  stations 24 to 27, x, z: 110, -10; 109, -10; 108, -10; 107, -10
0000006a fffffff6 00000069 fffffff6 00000068 fffffff6 00000068 fffffff5  stations 28 to 31, x, z: 106, -10; 105, -10; 104, -10; 104, -11
00000068 fffffff4 00000068 fffffff3 00000068 fffffff2  stations 32 to 34, x, z: 104, -12; 104, -13; 104, -14
00000003                                        tracks: 3
00000000                                        kind: string 0, deck_top
0000007c                                        length: 124
00000046 00000046 00000046 00000046 00000046 00000046 00000046 00000046  heights of stations 4 to 11: 70, 70, 70, 70, 70, 70, 70, 70
00000046 00000046 00000046 00000046 00000046 00000046 00000046 00000046  heights of stations 12 to 19: 70, 70, 70, 70, 70, 70, 70, 70
00000046 00000046 00000046 00000046 00000046 00000046 00000046 00000046  heights of stations 20 to 27: 70, 70, 70, 70, 70, 70, 70, 70
00000046 00000046 00000046 00000046 00000046 00000046 00000046  heights of stations 28 to 34: 70, 70, 70, 70, 70, 70, 70
00000001                                        kind: string 1, ground
0000007c                                        length: 124
0000003c 0000003c 0000003c 0000003c 0000003c 0000003c 0000003c 0000003c  heights of stations 4 to 11: 60, 60, 60, 60, 60, 60, 60, 60
0000003d 0000003d 0000003d 0000003d 0000003d 0000003d 0000003d 0000003c  heights of stations 12 to 19: 61, 61, 61, 61, 61, 61, 61, 60
0000003c 0000003c 0000003c 0000003c 0000003c 0000003c 0000003c 0000003c  heights of stations 20 to 27: 60, 60, 60, 60, 60, 60, 60, 60
0000003c 0000003c 0000003c 0000003c 0000003c 80000000 80000000  heights of stations 28 to 34: 60, 60, 60, 60, 60, not known, not known
00000002                                        kind: string 2, soffit
0000007c                                        length: 124
00000044 00000044 00000044 00000044 00000044 00000044 00000044 00000044  heights of stations 4 to 11: 68, 68, 68, 68, 68, 68, 68, 68
00000044 00000044 00000044 00000044 00000044 00000044 00000044 00000044  heights of stations 12 to 19: 68, 68, 68, 68, 68, 68, 68, 68
00000044 00000044 00000044 00000044 00000044 00000044 00000044 00000044  heights of stations 20 to 27: 68, 68, 68, 68, 68, 68, 68, 68
00000044 00000044 00000044 00000044 00000044 00000044 00000044  heights of stations 28 to 34: 68, 68, 68, 68, 68, 68, 68
00000005                                        marks: 5
00000003                                        mark 0, kind: string 3, support
0000001e                                        length: 30
00000006 00000006 0000006a ffffffec             station, planned station, x, z: 6, 6, 106, -20
00                                              side: 0, center
00                                              outcome: 0, placed
ffffffff                                        reason: none
0000003b 0000005a                               lowest and highest block: 59, 90
00000003                                        mark 1, kind: string 3, support
0000001e                                        length: 30
00000009 0000000a 0000006d ffffffef             station, planned station, x, z: 9, 10, 109, -17
02                                              side: 2, right
01                                              outcome: 1, moved
00000004                                        reason: string 4, no_bearing
0000003a 00000043                               lowest and highest block: 58, 67
00000003                                        mark 2, kind: string 3, support
0000001e                                        length: 30
0000000a 0000000a 0000006e ffffffea             station, planned station, x, z: 10, 10, 110, -22
01                                              side: 1, left
00                                              outcome: 0, placed
ffffffff                                        reason: none
0000003c 00000043                               lowest and highest block: 60, 67
00000003                                        mark 3, kind: string 3, support
00000016                                        length: 22
00000016 00000016 00000072 fffffff6             station, planned station, x, z: 22, 22, 114, -10
01                                              side: 1, left
02                                              outcome: 2, left out
00000005                                        reason: string 5, over_road
00000003                                        mark 4, kind: string 3, support
00000016                                        length: 22
00000016 00000016 0000006e fffffff6             station, planned station, x, z: 22, 22, 110, -10
02                                              side: 2, right
02                                              outcome: 2, left out
00000005                                        reason: string 5, over_road
00000002                                        bands: 2
00000006                                        band 0, kind: string 6, road
00000018                                        length: 24
00000007                                        name: string 7, lane
00000014 00000018                               first and last station: 20, 24
0000003c                                        height of its surface: 60
00000004 00000007                               clear height asked and found: 4, 7
00000008                                        band 1, kind: string 8, water
00000018                                        length: 24
ffffffff                                        name: none
0000000c 00000012                               first and last station: 12, 18
0000003d                                        height of its surface: 61
00000006 00000006                               clear height asked and found: 6, 6
00000002                                        lines: 2
00000009                                        line 0, kind: string 9, face
0000001c                                        length: 28
00000002                                        positions: 2
00000066 fffffff2 00000044                      x, z, y: 102, -14, 68
0000006b fffffff2 00000044                      x, z, y: 107, -14, 68
00000009                                        line 1, kind: string 9, face
0000001c                                        length: 28
00000002                                        positions: 2
00000069 ffffffea 00000044                      x, z, y: 105, -22, 68
00000069 ffffffef 00000044                      x, z, y: 105, -17, 68
0000041f                                        length of the drawing section: 1055
4c16c02d                                        CRC-32 of everything above
```
