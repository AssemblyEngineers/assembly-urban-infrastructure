"""The stops of the demo world, and the datapack that leads a player from one to the next.

The datapack is plain 1.20.1: a click in chat runs `/trigger`, which needs no operator rights, and a
function moves the player. The bar at the top names the plot the player is in, wherever they fly.
"""

from dataclasses import dataclass
import io
import json
import math
import tarfile

TOP = 319
BOTTOM = -64
EYES = 1.62


@dataclass(frozen=True)
class View:
    """A place to stand and the point to look at. `walk` puts the player on their feet there."""

    label: str
    at: tuple
    look: tuple
    walk: bool = False


@dataclass(frozen=True)
class Stop:
    """One stop. Its plot is `plot`, the first and last x and z, at `heights`, the first and last y.
    `more` holds further plots of the stop, each with its heights. The bar names the stop in all of
    them, and they hold every view. Going to a view of a `night` stop sets the time to midnight, and
    going to any other view sets it to noon."""

    title: str
    kit: str
    ticket: str
    plot: tuple
    question: str
    views: tuple
    night: bool = False
    heights: tuple = (BOTTOM, TOP)
    more: tuple = ()

    def parts(self):
        return ((self.plot, self.heights), *self.more)


# Where one stop lies over another, on the ground of the combined site, whose top block is at y 7. A
# player is nearly two blocks tall, so the two blocks between these keep anyone from being in both.
UNDER_GROUND, OVER_GROUND = (BOTTOM, 5), (8, TOP)

STOPS = (
    Stop(
        "Straight climb",
        "plain stone",
        "ASS-232",
        (0, 139, 0, 47),
        "Does the deck climb evenly, and are its steps comfortable to walk?",
        (
            View("from the side", (26, 27, 47), (70, 14, 22)),
            View("on the deck", (18, 10, 24), (128, 25, 24), True),
        ),
    ),
    Stop(
        "Climb around a curve",
        "modern concrete, lamps",
        "ASS-232",
        (0, 139, 48, 175),
        "Do the deck, its parapets and the lamps stay smooth through the bend?",
        (
            View("from inside the bend", (52, 36, 112), (92, 14, 80)),
            View("on the deck", (62, 15, 72), (94, 16, 74), True),
        ),
    ),
    Stop(
        "Climbing arch",
        "plain stone",
        "ASS-232",
        (140, 271, 0, 49),
        "Does the arch look right when one end is higher than the other?",
        (
            View("from the gorge", (144, 34, 49), (200, 20, 22)),
            View("on the deck", (152, 18, 24), (250, 23, 24), True),
        ),
    ),
    Stop(
        "Covered bridge",
        "timber",
        "ASS-235",
        (140, 271, 103, 134),
        "Would you take this for a covered bridge, inside and out?",
        (
            View("from the bank", (172, 15, 133), (198, 11, 120)),
            View("inside", (186, 9, 120), (211, 11, 120), True),
        ),
    ),
    Stop(
        "Cable-stayed bridge",
        "modern concrete",
        "ASS-235",
        (140, 271, 50, 102),
        "Do the cables read as straight lines, and does the pylon suit the span?",
        (
            View("from the river", (160, 20, 101), (196, 16, 80)),
            View("on the deck", (156, 9, 80), (186, 24, 80), True),
        ),
    ),
    Stop(
        "Floating bowstring",
        "modern concrete",
        "ASS-235",
        (140, 271, 135, 175),
        "Nothing holds this one up, on purpose. Is that clear, and does it look good?",
        (
            View("from the shore", (160, 17, 172), (194, 12, 152)),
            View("on the deck", (172, 12, 152), (217, 14, 152), True),
        ),
    ),
    Stop(
        "Hump",
        "plain stone, lamps",
        "ASS-232",
        (0, 159, 176, 207),
        "Does it rise and fall evenly, and is the level part on top right?",
        (
            View("from the side", (30, 30, 207), (76, 13, 192)),
            View("on the deck", (20, 13, 192), (76, 20, 192), True),
        ),
    ),
    Stop(
        "S curve",
        "modern concrete, lamps",
        "ASS-232",
        (0, 271, 208, 271),
        "Two bends in one climb: do the parapets stay whole through both?",
        (
            View("from the side", (28, 36, 262), (84, 20, 236)),
            View("on the deck", (50, 18, 216), (74, 20, 222), True),
        ),
    ),
    Stop(
        "Steep ramp",
        "plain stone, lamps",
        "ASS-232",
        (160, 271, 176, 207),
        "This climbs 1 block in 4. Is that too steep to build, or fine if you ask for it?",
        (
            View("from the side", (172, 32, 207), (220, 18, 191)),
            View("on the deck", (176, 13, 192), (264, 34, 192), True),
        ),
    ),
    Stop(
        "Tunnel",
        "modern concrete",
        "ASS-219",
        (0, 135, 288, 351),
        "Do the mouths look finished? The fence and the torch before the first one have to stay.",
        (
            View("from outside", (8, 14, 296), (28, 11, 308)),
            View("inside", (34, 8, 308), (62, 10, 312), True),
        ),
    ),
    Stop(
        "Walls",
        "plain stone, modern concrete",
        "ASS-216",
        (136, 271, 288, 351),
        "Does the tall wall suit the ground it holds, and does the low one bend well?",
        (
            View("from the corner", (244, 24, 344), (206, 12, 320)),
            View("along the foot", (156, 8, 328), (204, 13, 321), True),
        ),
    ),
    Stop(
        "Slanted tunnel",
        "plain stone",
        "ASS-221",
        (0, 135, 352, 463),
        "One mouth is on a slant and the other in a bend. Do both look built on purpose?",
        (
            View("the slanted mouth", (8, 22, 392), (42, 12, 396)),
            View("the mouth in the bend", (124, 22, 392), (92, 12, 408)),
            View("inside", (50, 8, 398), (80, 10, 409), True),
        ),
    ),
    Stop(
        "Tunnel in sand and gravel",
        "modern concrete",
        "ASS-221",
        (136, 271, 352, 463),
        "One side is sand and the other gravel. Do the slopes and both mouths look tidy?",
        (
            View("the sandy mouth", (146, 24, 398), (178, 12, 408)),
            View("the gravel mouth", (258, 24, 398), (226, 12, 408)),
            View("inside", (190, 8, 408), (215, 10, 408), True),
        ),
    ),
    # From here on the plots are parts of one site, the proof's with every kind of structure.
    Stop(
        "Road past the cut wall",
        "every kind",
        "ASS-572",
        (62, 103, 480, 519),
        "Do the cut wall, the lamps and the road up to the bridge look as if they belong together?",
        (
            View("from the air", (63, 24, 519), (86, 9, 509)),
            View("on the road", (64, 8, 512), (108, 12, 512), True),
            View("on top of the wall", (76, 21, 506), (94, 9, 514), True),
        ),
    ),
    Stop(
        "Bridge into the tunnel",
        "every kind",
        "ASS-572",
        (104, 135, 480, 519),
        "Can you walk over the truss bridge into the tunnel with no step or gap on the way?",
        (
            View("from the valley", (106, 17, 488), (124, 8, 512)),
            View("on the bridge", (108, 8, 512), (152, 11, 512), True),
            View("in the mouth", (153, 8, 512), (180, 10, 512), True),
        ),
        # East of the valley the sewer runs under the road.
        more=(((136, 155, 480, 519), OVER_GROUND),),
    ),
    Stop(
        "Canal, lock and weir",
        "every kind",
        "ASS-572",
        (62, 103, 520, 543),
        "Does each stretch of the canal hold its own level, with a lock and a weir that look right?",
        (
            View("from the side", (83, 18, 543), (81, 3, 528)),
            View("on the lock wall", (72, 9, 531), (92, 2, 528), True),
            View("below the weir", (100, 9, 535), (87, 2, 528)),
        ),
    ),
    Stop(
        "Culvert under the road",
        "every kind",
        "ASS-572",
        (0, 61, 480, 543),
        "Does the stream run through under the road, and are both mouths and the bank tidy?",
        (
            View("the south mouth", (55, 4, 529), (55, 1, 518)),
            View("the north mouth", (55, 4, 495), (55, 1, 506)),
            View("on the road above", (48, 8, 512), (70, 8, 512), True),
        ),
    ),
    Stop(
        "Sewer and its shafts",
        "every kind",
        "ASS-572",
        (104, 155, 520, 543),
        "Is there room to walk the sewer, and can you climb the ladder and open the hatch?",
        (
            View("inside", (142, -4, 527), (142, -3, 500), True),
            View("a shaft from above", (143, 10, 532), (141, 7, 530)),
        ),
        more=(((136, 155, 480, 519), UNDER_GROUND),),
    ),
    Stop(
        "Lamps and tunnel at night",
        "every kind",
        "ASS-572",
        (156, 271, 480, 543),
        "Do the lamps light the road and the bridge well, and can you see your way in the tunnel?",
        (
            View("the lamps from above", (157, 28, 498), (104, 9, 514)),
            View("out of the tunnel", (158, 8, 512), (108, 14, 512), True),
            View("inside the tunnel", (196, 8, 512), (160, 10, 512), True),
        ),
        True,
    ),
    Stop(
        "Joins on a slanted road",
        "modern concrete",
        "ASS-643",
        (0, 271, 544, 639),
        "On both roads, do the bridge and the tunnel meet with no step, gap or leftover block?",
        (
            View("side of the joint", (59, 8, 615), (75, 9, 593), True),
            View("into the tunnel", (65, 8, 590), (90, 10, 598), True),
            View("out of the other tunnel", (201, 8, 601), (180, 8, 580), True),
        ),
    ),
)
START = View("start", (-12, 70, 136), (110, 10, 136))
# One trigger carries every click. A view is 10 * stop + view, and these are below the first.
LIST, WALK, FLY = 1, 2, 3
# An answer is one of these plus its stop, since a player may have flown on before they click. They
# are above every view, up to 99 stops.
GOOD, OFF = 1000, 2000


def view_number(stop, view):
    return 10 * stop + view


def text(words, color="white", **more):
    return {"text": words, "color": color, **more}


def button(words, value, color, hint):
    return text(
        f"[{words}]",
        color,
        clickEvent={"action": "run_command", "value": f"/trigger demo set {value}"},
        hoverEvent={"action": "show_text", "contents": hint},
    )


def tell(*parts):
    return "tellraw @s " + json.dumps(["", *parts], ensure_ascii=False)


def angles(view):
    """The yaw and pitch that look from the player's eyes at the view's point."""
    x, y, z = (to - at for at, to in zip(view.at, view.look, strict=True))
    yaw = math.degrees(math.atan2(-x, z))
    pitch = -math.degrees(math.atan2(y - EYES, math.hypot(x, z)))
    return round(yaw, 1), round(pitch, 1)


def go(view, night=False):
    """Take the player to the view. The server's daylight cycle stands still, so the time that is set
    here stays until another view is opened, and it is the same for every player."""
    mode = "adventure" if view.walk else "spectator"
    return [
        f"time set {'midnight' if night else 'noon'}",
        f"gamemode {mode} @s",
        " ".join(map(str, ("tp @s", *view.at, *angles(view)))),
    ]


def bar_name(number, stop, version):
    return f"{number} · {stop.title} · {stop.kit} · {stop.ticket} · {version}"


def stop_menu(number, stop):
    """What the chat shows at a stop: its question and everything there is to click."""
    views = []
    for place, view in enumerate(stop.views, 1):
        value = view_number(number, place)
        views += [button(view.label, value, "aqua", "Go there"), " "]
    following = number % len(STOPS) + 1
    return [
        tell(""),
        tell(text(f"{number} of {len(STOPS)}  {stop.title}", "gold", bold=True)),
        tell(text(stop.question)),
        tell(text("Look: ", "gray"), *views),
        tell(
            button("looks good", GOOD + number, "green", "Save that this one is fine"),
            " ",
            button("something's off", OFF + number, "red", "Save that something is wrong here"),
            " ",
            button("next stop", view_number(following, 1), "yellow", STOPS[following - 1].title),
            " ",
            button("all stops", LIST, "gray", "Show the list"),
        ),
    ]


def list_menu(version, seen):
    """The list of stops. One that nobody has answered for is new, unless nobody ever answered."""
    lines = [
        tell(""),
        tell(
            text("Things to look at", "gold", bold=True),
            text(f"  built from {version}", "gray"),
        ),
    ]
    for number, stop in enumerate(STOPS, 1):
        entry = button(f"{number}  {stop.title}", view_number(number, 1), "aqua", stop.question)
        new = [text("  new", "green", bold=True)] if seen and stop.title not in seen else []
        lines.append(tell(entry, text(f"  {stop.kit}", "gray"), *new))
    lines += [
        tell(
            text("Click a stop, or start at 1. Anything you type in chat is saved with the place.")
        ),
        tell(
            button("walk", WALK, "yellow", "Stand on blocks"),
            " ",
            button("fly", FLY, "yellow", "Fly through anything"),
        ),
    ]
    return lines


def functions(version, seen=()):
    """The datapack's functions by name, each a list of commands. `seen` holds the titles of the
    stops that somebody has answered for."""
    made = {
        "load": [
            "scoreboard objectives add demo trigger",
            "scoreboard objectives add demo_stop dummy",
            "scoreboard objectives add demo_left minecraft.custom:minecraft.leave_game",
            # A click must not answer with a line of its own. The server's log still has it.
            "gamerule sendCommandFeedback false",
            "gamerule announceAdvancements false",
        ],
        "tick": [
            "scoreboard players enable @a demo",
            "tag @a[scores={demo_left=1..}] remove demo_met",
            "scoreboard players set @a demo_left 0",
            "execute as @a[tag=!demo_met] run function demo:join",
            "execute as @a[scores={demo=1..}] run function demo:click",
            "function demo:where",
        ],
        "join": [
            "tag @s add demo_met",
            "scoreboard players set @s demo_stop 0",
            *go(START),
            "function demo:list",
        ],
        "list": list_menu(version, seen),
        "click": [],
        "where": [],
        "good": [tell(text("Saved: looks good. ", "green"), text("Type in chat to add a remark."))],
        "off": [
            tell(
                text("Saved: something's off. ", "red"),
                text("Say what in chat, and take a screenshot with F2 if it helps."),
            )
        ],
    }
    for value, action in (
        (LIST, "function demo:list"),
        (WALK, "gamemode adventure @s"),
        (FLY, "gamemode spectator @s"),
        (f"{GOOD}..{GOOD + 99}", "function demo:good"),
        (f"{OFF}..{OFF + 99}", "function demo:off"),
    ):
        made["click"].append(f"execute if score @s demo matches {value} run {action}")

    for number, stop in enumerate(STOPS, 1):
        bar = f"demo:stop{number}"
        name = json.dumps(bar_name(number, stop, version), ensure_ascii=False)
        made["load"] += [
            f"bossbar add {bar} {name}",
            f"bossbar set {bar} name {name}",
            f"bossbar set {bar} color yellow",
            f"bossbar set {bar} max 1",
        ]
        for (x1, x2, z1, z2), (y1, y2) in stop.parts():
            inside = f"x={x1},y={y1},z={z1},dx={x2 - x1},dy={y2 - y1},dz={z2 - z1}"
            made["where"].append(f"scoreboard players set @a[{inside}] demo_stop {number}")
        made["where"].append(f"bossbar set {bar} players @a[scores={{demo_stop={number}}}]")
        made[f"stop{number}"] = stop_menu(number, stop)
        for place, view in enumerate(stop.views, 1):
            value = view_number(number, place)
            made[f"view{value}"] = [
                *go(view, stop.night),
                f"scoreboard players set @s demo_stop {number}",
                f"function demo:stop{number}",
            ]
            made["click"].append(
                f"execute if score @s demo matches {value} run function demo:view{value}"
            )
    made["click"].append("scoreboard players set @s demo 0")
    # A fall from a deck is no reason to start over.
    made["tick"].append("effect give @a[gamemode=adventure] minecraft:resistance 5 4 true")
    return made


def datapack(version, seen=()):
    """The datapack as a tar archive to unpack in the server's /data."""
    files = {"pack.mcmeta": json.dumps({"pack": {"pack_format": 15, "description": "Demo tour"}})}
    for name, commands in functions(version, seen).items():
        files[f"data/demo/functions/{name}.mcfunction"] = "\n".join(commands) + "\n"
    for tag in ("load", "tick"):
        files[f"data/minecraft/tags/functions/{tag}.json"] = json.dumps({"values": [f"demo:{tag}"]})

    output = io.BytesIO()
    with tarfile.open(fileobj=output, mode="w") as archive:
        for name, content in sorted(files.items()):
            data = content.encode()
            entry = tarfile.TarInfo("world/datapacks/demo/" + name)
            entry.size, entry.uid, entry.gid = len(data), 1000, 1000
            archive.addfile(entry, io.BytesIO(data))
    return output.getvalue()
