package urban_infrastructure.authoring.check;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// The table of rows, in the order a report lists them. A later slice adds its rows here, and the
/// runner stays as it is.
final class CheckRows {
  private static final Set<CheckKind> BRIDGES = Set.of(CheckKind.BRIDGE);

  private static final Set<CheckKind> FIXTURES = Set.of(CheckKind.FIXTURES);

  private static final Set<CheckKind> ALL = Set.of(CheckKind.BRIDGE, CheckKind.FIXTURES);

  private static final String WATER_UNCHANGED = "water_unchanged";

  static final List<CheckRow> TABLE =
      List.of(
          new CheckRow(
              "supports_reach_bearing",
              "Every column of a support that stands on the ground and every abutment reaches its"
                  + " bearing with no gap under it, every cap is held, and a leg that ends in the"
                  + " air reaches as far down as its support says.",
              BRIDGES,
              CheckSupports::unsupported),
          new CheckRow(
              "fixed_supports_on_bearing",
              "Every support at a fixed place that stands on the ground is on its bearing.",
              BRIDGES,
              CheckJoined::unfounded),
          new CheckRow(
              "nothing_floats",
              "Unless the type lets its cells float, every cell connects through the structure and"
                  + " the deck it carries to a support that stands on the ground, an abutment, a"
                  + " piece of a deck that lies on natural bearing, or a carried deck that lies on"
                  + " the ground.",
              BRIDGES,
              CheckSupports::floating),
          new CheckRow(
              "guides_are_continuous",
              "Every built guide is in one piece and reaches what holds it and what it joins.",
              BRIDGES,
              CheckJoined::brokenGuides),
          new CheckRow(
              "braces_reach_both_ends",
              "Every brace line is whole and reaches both the things it joins.",
              BRIDGES,
              CheckJoined::brokenBraces),
          new CheckRow(
              "roadway_is_clear",
              "No guide or support beside the deck stands over it within the clear height of the"
                  + " type, its outermost blocks apart, and no brace from them within that of its"
                  + " record or of the type. A gentler bend, guides further out (across) or a lower"
                  + " clear_over_deck keeps them off it.",
              BRIDGES,
              CheckJoined::overDeck),
          new CheckRow(
              "fixed_supports_are_apart",
              "Two fixed supports of different parts with a station between them share no block. A"
                  + " longer bridge, a gentler bend or one part for both keeps them apart.",
              BRIDGES,
              CheckJoined::overlapping),
          new CheckRow(
              "deck_is_continuous",
              "The deck covers every column of a station that is not in a gap and none of one that"
                  + " is, is in one piece where it has no gap, and has no hole and no step larger"
                  + " than max_step.",
              BRIDGES,
              CheckDeck::broken),
          new CheckRow(
              "clearance_below",
              "Nothing stands in the clear height over a road or water below.",
              ALL,
              CheckBlocks::inClearance,
              CheckBlocks::leastRoom),
          new CheckRow(
              "cells_allowed",
              "No cell is in a keep box, a protection, a roadway or the carried deck, takes a block"
                  + " the structure may not replace or is one the snapshot lacks.",
              ALL,
              CheckBlocks::forbidden),
          new CheckRow(
              "inside_declared_box",
              "Every cell is inside the box the solver declared.",
              ALL,
              CheckBlocks::outsideBox),
          new CheckRow(
              "removals_allowed",
              "Only natural blocks and the structure's own cells are removed.",
              ALL,
              CheckBlocks::removedOthers),
          new CheckRow(
              WATER_UNCHANGED,
              "No water changes, by the plan or by itself after it, but where a column of a support or an"
                  + " abutment stands, or a block of fixtures holds it.",
              ALL,
              CheckBlocks::changedWater),
          new CheckRow(
              "parts_stand",
              "Every part stands on a solid cell.",
              FIXTURES,
              CheckFixtures::unsupported),
          new CheckRow(
              "links_meet_parts",
              "Every run meets a part at both of its ends.",
              FIXTURES,
              CheckFixtures::loose));

  private CheckRows() {}

  /// Where the first source that fails `water_unchanged` in fixtures could run to, in words. A
  /// bridge says so itself before it is checked.
  static String spills(CheckRow row, CheckCells cells, List<Position> failing) {
    if (!row.name().equals(WATER_UNCHANGED) || cells.request().kind() != CheckKind.FIXTURES) {
      return "";
    }
    Map<Position, Position> spills = CheckWater.formed(cells).spills();
    return failing.stream()
        .filter(spills::containsKey)
        .findFirst()
        .map(
            at -> " A source at " + told(at) + " could pour out into " + told(spills.get(at)) + ".")
        .orElse("");
  }

  private static String told(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }
}
