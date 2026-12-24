package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.air;
import static urban_infrastructure.authoring.check.CheckCells.contains;
import static urban_infrastructure.authoring.check.CheckCells.holdsWater;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.KeepOut;

/// The rows about where a structure's cells are and which blocks they take.
final class CheckBlocks {
  private CheckBlocks() {}

  /// The set cells in the clear height over a roadway or a water. The columns of supports and
  /// abutments stand in water, which a structure that may not have them there has to see to when it
  /// places them.
  static List<Position> inClearance(CheckCells cells) {
    var inside = new ArrayList<Position>();
    for (CheckClearance road : cells.request().roads()) {
      inside.addAll(above(cells, road));
    }
    for (CheckClearance water : cells.request().water()) {
      above(cells, water).stream().filter(at -> cells.support(at).isEmpty()).forEach(inside::add);
    }
    return inside;
  }

  private static List<Position> above(CheckCells cells, CheckClearance under) {
    var above = new ArrayList<Position>();
    for (Position surface : under.cells()) {
      for (long height = 1; height <= under.clear(); height++) {
        Position at = CheckCells.up(surface, height);
        if (cells.set().containsKey(at)) {
          above.add(at);
        }
      }
    }
    return above;
  }

  /// The cells, set or cleared, in a keep box, a protection or a roadway, and the set cells that
  /// are a block of the carried deck or whose block the structure may not replace.
  static List<Position> forbidden(CheckCells cells) {
    KeepOut keepOut = cells.request().keepOut();
    var boxes = new ArrayList<Box>(keepOut.keep());
    boxes.addAll(keepOut.protections());

    var forbidden = new ArrayList<Position>();
    for (Position at : cells.touched()) {
      boolean kept =
          boxes.stream().anyMatch(box -> contains(box, at))
              || cells.request().roads().stream().anyMatch(road -> road.cells().contains(at));
      boolean taken = cells.set().containsKey(at) && !replaceable(cells, at);
      if (kept || taken) {
        forbidden.add(at);
      }
    }
    return forbidden;
  }

  private static boolean replaceable(CheckCells cells, Position at) {
    if (cells.request().carried().contains(at)) {
      return false;
    }
    if (cells.request().own().contains(at)) {
      return true;
    }
    Optional<BlockState> there = cells.block(at);
    return there
        .filter(state ->
            air(state)
                || holdsWater(state)
                || cells.request().world().natural().test(state.block()))
        .isPresent();
  }

  static List<Position> outsideBox(CheckCells cells) {
    Box declared = cells.request().declared();
    return cells.touched().stream().filter(at -> !contains(declared, at)).toList();
  }

  /// The cleared cells that hold a block that is neither natural nor the structure's own. Water is
  /// the water row's.
  static List<Position> removedOthers(CheckCells cells) {
    return cells.removed().stream()
        .filter(at -> !cells.request().own().contains(at))
        .filter(at ->
            cells
                .block(at)
                .filter(state ->
                    air(state)
                        || holdsWater(state)
                        || cells.request().world().natural().test(state.block()))
                .isEmpty())
        .toList();
  }

  /// The cleared cells that hold water, and the set cells that put water where there is none.
  static List<Position> changedWater(CheckCells cells) {
    var changed = new ArrayList<Position>();
    for (Position at : cells.removed()) {
      if (cells.block(at).filter(CheckCells::holdsWater).isPresent()) {
        changed.add(at);
      }
    }
    cells
        .set()
        .forEach((at, cell) -> {
          if (holdsWater(cell.state())
              && cells.block(at).filter(state -> !holdsWater(state)).isPresent()) {
            changed.add(at);
          }
        });
    return changed;
  }
}
