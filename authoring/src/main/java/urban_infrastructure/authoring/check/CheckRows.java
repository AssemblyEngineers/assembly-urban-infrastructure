package urban_infrastructure.authoring.check;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.Position;

/// The rows that hold for each structure, in the order a report lists them. The rows that only one
/// kind has are in a list of their own, which [CheckKind] puts before or after these.
final class CheckRows {
  private static final String WATER_UNCHANGED = "water_unchanged";

  static final List<CheckRow> EACH =
      List.of(
          new CheckRow(
              "clearance_below",
              "Nothing stands in the clear height over a road or water below.",
              CheckBlocks::inClearance,
              CheckBlocks::leastRoom),
          new CheckRow(
              "cells_allowed",
              "No cell is in a keep box, a protection, a roadway or the carried deck, takes a block"
                  + " the structure may not replace or is one the snapshot lacks.",
              CheckBlocks::forbidden),
          new CheckRow(
              "inside_declared_box",
              "Every cell is inside the box the solver declared.",
              CheckBlocks::outsideBox),
          new CheckRow(
              "removals_allowed",
              "Only natural blocks and the structure's own cells are removed.",
              CheckBlocks::removedOthers),
          new CheckRow(
              WATER_UNCHANGED,
              "No water changes, by the plan or by itself after it, but where a column of a support or an"
                  + " abutment stands, or a block of fixtures holds it.",
              CheckBlocks::changedWater));

  private CheckRows() {}

  /// Where the first source that fails `water_unchanged` in fixtures could run to, in words. A
  /// solve that knows where says so itself before it is checked.
  static String spills(CheckRow row, CheckCells cells, List<Position> failing) {
    if (!row.name().equals(WATER_UNCHANGED) || cells.request().kind() != CheckKind.FIXTURES) {
      return "";
    }
    Map<Position, Position> spills = CheckWater.formed(cells).spills();
    return failing.stream()
        .filter(spills::containsKey)
        .findFirst()
        .map(at ->
            " A source at "
                + told(at)
                + " could pour out into "
                + told(requireNonNull(spills.get(at)))
                + ".")
        .orElse("");
  }

  private static String told(Position at) {
    return "[" + at.x() + ", " + at.y() + ", " + at.z() + "]";
  }
}
