package urban_infrastructure.authoring;

import java.util.TreeSet;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckLock;

/// What the check is told of a laid lock.
final class LockChecked {
  /// How far past the lock's own columns, to each side, the upper water is followed.
  private static final int AROUND = 4;

  private LockChecked() {}

  static CheckLock of(LockDesign design, LockPlan plan) {
    LockShape shape = design.shape();
    var columns = new TreeSet<Position>(LockPlan.ORDER);
    var chamber = new TreeSet<Position>(LockPlan.ORDER);
    var gates = new TreeSet<Position>(LockPlan.ORDER);
    var upperOpening = new TreeSet<Position>(LockPlan.ORDER);
    var lowerOpening = new TreeSet<Position>(LockPlan.ORDER);
    plan.columns()
        .forEach((column, held) -> {
          columns.add(column);
          switch (held.kind()) {
            case CHAMBER -> chamber.add(column);
            case UPPER_GATE -> {
              gates.add(column);
              opening(design, column, design.ends().upper(), upperOpening);
            }
            case LOWER_GATE -> {
              gates.add(column);
              opening(design, column, design.ends().lower(), lowerOpening);
            }
            case WALL -> {}
          }
        });
    var water = new TreeSet<Position>(LockPlan.ORDER);
    plan.cells()
        .forEach((at, part) -> {
          if (part.equals(design.parts().water())) {
            water.add(at);
          }
        });
    var around = new TreeSet<Position>(LockPlan.ORDER);
    for (long u = -2; u <= shape.length() + 1; u++) {
      for (long v = plan.leftmost() - AROUND; v <= plan.rightmost() + AROUND; v++) {
        around.add(shape.column(u, v));
      }
    }
    return new CheckLock(
        columns,
        chamber,
        gates,
        upperOpening,
        lowerOpening,
        design.open(),
        design.floor(),
        design.ends().upper().level(),
        upstream(design, plan),
        downstream(design, plan),
        around,
        water,
        at -> planned(design.ends().upper(), at) || planned(design.ends().lower(), at),
        state -> WallSealBlocks.full(state) && !WallSealBlocks.falls(state),
        plan.tight());
  }

  private static void opening(
      LockDesign design, Position column, LockEnds.Water side, TreeSet<Position> cells) {
    for (long y = side.bed() + 1; y <= design.top(); y++) {
      cells.add(new Position(column.x(), y, column.z()));
    }
  }

  /// Whether a named body is going to put water into a cell.
  private static boolean planned(LockEnds.Water water, Position at) {
    return at.y() > water.bed()
        && at.y() <= water.level()
        && water.body().filter(body -> body.covers(at)).isPresent();
  }

  /// The water of the upper side in the row past the upper gate and its head wall.
  private static TreeSet<Position> upstream(LockDesign design, LockPlan plan) {
    LockShape shape = design.shape();
    LockEnds.Water upper = design.ends().upper();
    var cells = new TreeSet<Position>(LockPlan.ORDER);
    for (long v = plan.leftmost(); v <= plan.rightmost(); v++) {
      if (!plan.columns().containsKey(shape.column(0, v))) {
        continue;
      }
      Position past = shape.column(-1, v);
      for (long y = upper.bed() + 1; y <= upper.level(); y++) {
        Position at = new Position(past.x(), y, past.z());
        boolean wet =
            planned(upper, at)
                || StructureBlocks.block(design.world(), at)
                    .filter(state -> SupportBlocks.WATER.contains(state.block()))
                    .isPresent();
        if (wet) {
          cells.add(at);
        }
      }
    }
    return cells;
  }

  /// The columns past the lower gate and its head wall.
  private static TreeSet<Position> downstream(LockDesign design, LockPlan plan) {
    LockShape shape = design.shape();
    var columns = new TreeSet<Position>(LockPlan.ORDER);
    for (long v = plan.leftmost(); v <= plan.rightmost(); v++) {
      if (plan.columns().containsKey(shape.column(shape.length(), v))) {
        columns.add(shape.column(shape.length() + 1, v));
      }
    }
    return columns;
  }
}
