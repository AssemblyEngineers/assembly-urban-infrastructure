"""Two components that depend on this one, against the real runtime, over the gorge of the bridge
checks.

`lanefixture` is built against the published jars. Its lane finds where it stands on nothing,
tries a bridge there with the libraries and proposes one. `pennantfixture` has a part kind, which
a design binds to a bridge's slot.
"""

import json
from pathlib import Path
from urllib.parse import unquote, urlsplit

from fixture_acceptance import accept_solution, digest
from fixture_ae import run
from fixture_bridge import BRIDGE_FILES, DECK, own, planned, selectors, solve_and_accept
from fixture_publication import private_site

# A lane 5 wide from one terrace to the other. Its stations 2 to 25 are over the gorge.
LANE = f"""lane causeway {{
  line = [[2, {DECK}, 16], [29, {DECK}, 16]]
  width = 5
  over = std_bents
  kit = "urban_infrastructure:kits/plain_stone.aekit"
}}
"""
# What the lane's solve proposes, as the Engine prints it at the end of the lane's file.
PROPOSED = """bridge causeway_bridge {
  carries = causeway
  from = 1
  to = 26
  type = std_bents
}
"""
SOLVE_LANE = ("causeway", "--component", "lanefixture", "--solver", "crossing")


def use(site, component, design):
    """A site of one design file, which may also use the kinds of one more component."""
    for name in ("post.ae", "road.ae", "structure.ae", "types.ae"):
        (site / name).unlink()
    settings = site / "site.ae"
    text = settings.read_text()
    edited = text.replace('"structurefixture"]', f'"structurefixture", "{component}"]')
    assert edited != text, text
    settings.write_text(edited)
    (site / "design.ae").write_text(design)


def design_changes(result):
    return [one for one in result["edit"]["documentChanges"] if one["kind"] == "designFile"]


def offset(text, position):
    """The index in an ASCII text of a line and character, both counted from 0."""
    lines = text.splitlines(keepends=True)
    return sum(map(len, lines[: position["line"]])) + position["character"]


def accept_with_edits(site, result, element):
    """Accept a solve that proposes design edits beside its solved file: what `accept_solution`
    takes, and then each edited design file, while it still holds what the solver read."""
    changes = design_changes(result)
    others = [one for one in result["edit"]["documentChanges"] if one["kind"] != "designFile"]
    edit = {**result["edit"], "documentChanges": others}
    accept_solution(site, {**result, "edit": edit}, element, "solved", "design.ae")
    for change in changes:
        path = Path(unquote(urlsplit(change["uri"]).path))
        assert digest(path.read_bytes()) == change["fingerprint"], change
        text = path.read_text()
        assert text.isascii(), text
        spans = [
            (offset(text, one["range"]["start"]), offset(text, one["range"]["end"]), one["newText"])
            for one in change["edits"]
        ]
        for start, end, new in sorted(spans, reverse=True):
            text = text[:start] + new + text[end:]
        path.write_text(text)


def a_lane_that_proposes_its_bridge(runtime, target):
    """The lane's solve proposes a bridge in its own review. Once that is accepted the bridge is
    pending, a second solve of the lane proposes nothing, and the solved bridge carries the lane."""
    ae = runtime / "ae"
    with private_site(target) as site:
        use(site, "lanefixture", LANE)
        inputs = selectors(site)
        finished = run(ae, site, "solve", "--stale", *inputs)[-1]
        (result,) = finished["review"]
        assert result["outcome"] == "done", result
        assert finished["pending"] == ["causeway_bridge"], finished
        assert len(design_changes(result)) == 1, result
        summary = result["report"]["summary"]
        assert summary == "Stations 2 to 25 need causeway_bridge, which is proposed.", summary
        accept_with_edits(site, result, "causeway")

        written = (site / "design.ae").read_text()
        assert written.startswith(LANE), written
        assert written[len(LANE) :].strip() == PROPOSED.strip(), written

        again = run(ae, site, "solve", *SOLVE_LANE, *inputs)[-1]["result"]
        assert again["outcome"] == "done" and design_changes(again) == [], again

        summaries = solve_and_accept(
            ae, site, inputs, {"causeway_bridge": ("design.ae", BRIDGE_FILES)}
        )
        assert summaries["causeway_bridge"].startswith("2 spans"), summaries
        cells, _ = planned(ae, site, inputs)
        # The lane lays its own deck, and the bridge builds under it alone.
        assert {y for _, y, _ in cells["causeway"]} == {DECK}, cells["causeway"]
        assert max(y for _, y, _ in cells["causeway_bridge"]) == DECK - 1, cells

        # Without its bridge the lane's span is carried by nothing.
        (site / "design.ae").write_text(LANE)
        for saved in (site / "data/solved").glob("causeway_bridge.*"):
            saved.unlink()
        event = run(ae, site, "plan", *inputs)[-1]
        assert [finding["code"] for finding in event["findings"]] == ["AE4173"], event
        assert json.loads((site / event["path"] / "manifest.json").read_bytes())["blocking"], event
    print("proposed, solved and planned the bridge of a lane")


def pennants_on_a_bridge(runtime, target):
    """A part kind of another component stands its part at each place of a bridge's slot."""
    ae = runtime / "ae"
    with private_site(target) as site:
        use(
            site,
            "pennantfixture",
            own("deck", 16, "type = std_bents")
            + "pennant flags {\n  on = deck\n  slot = parapet_left\n}\n",
        )
        inputs = selectors(site)
        solve_and_accept(ae, site, inputs, {"deck": ("design.ae", BRIDGE_FILES)})
        cells, _ = planned(ae, site, inputs)
        flags = cells["flags"]
        # The line runs east, so its left is toward the lower z. The parapet fills the slot's own
        # places, at DECK + 1.
        assert {to for _, to in flags.values()} == {"minecraft:polished_andesite"}, flags
        assert {(x, z) for x, _, z in flags} == {(x, 14) for x in range(2, 30)}, sorted(flags)
        assert {y for _, y, _ in flags} == {DECK + 2}, sorted(flags)
    print("stood pennants on a bridge's slot")


DEPENDENT_CHECKS = (a_lane_that_proposes_its_bridge, pennants_on_a_bridge)
