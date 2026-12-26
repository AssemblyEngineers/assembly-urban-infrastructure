package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.Set;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The ground a lock asks of an earthwork that fits it. Each column is held by itself, with a face
/// on all four sides, so that no slope leads from it: walls and closed gates at their top, the
/// chamber at its floor and an open gate at its sill, both kept clear above. What holds water
/// seals, up to the upper level, and an open gate and what its water reaches is a spill.
///
/// The lock's own cells are claimed by the solve, as every structure's are.
final class LockFormation {
  private static final Formation.Side[] SIDES = {
    Formation.Side.WEST, Formation.Side.EAST, Formation.Side.NORTH, Formation.Side.SOUTH
  };

  private final LockDesign design;
  private final LockPlan plan;
  private final StructureFormation formation;

  /// What the lock keeps empty in this solve.
  private final Set<Position> emptied;

  private LockFormation(
      LockDesign design, LockPlan plan, StructureFormation formation, Set<Position> emptied) {
    this.design = design;
    this.plan = plan;
    this.formation = formation;
    this.emptied = emptied;
  }

  static void claim(
      LockDesign design, LockPlan plan, StructureFormation formation, Set<Position> emptied) {
    var claim = new LockFormation(design, plan, formation, emptied);
    plan.columns().forEach(claim::column);
  }

  private void column(Position column, LockPlan.Held held) {
    long top = design.top();
    long upper = design.ends().upper().level();
    switch (held.kind()) {
      case WALL -> {
        hold(column, Math.max(top, held.surface()), 0);
        seal(column, held.bottom(), upper);
      }
      case CHAMBER -> {
        hold(column, design.floor(), Math.max(top, held.surface()) - design.floor());
        if (design.open()) {
          spill(column, design.floor() + 1, upper);
        }
      }
      case UPPER_GATE -> gate(column, held, design.ends().upper());
      case LOWER_GATE -> gate(column, held, design.ends().lower());
    }
  }

  private void gate(Position column, LockPlan.Held held, LockEnds.Water side) {
    long top = design.top();
    long upper = design.ends().upper().level();
    if (design.open()) {
      hold(column, side.bed(), Math.max(top, held.surface()) - side.bed());
      seal(column, held.bottom(), side.bed());
      spill(column, side.bed() + 1, upper);
    } else {
      hold(column, top, Math.max(0, held.surface() - top));
      seal(column, held.bottom(), upper);
    }
  }

  private void hold(Position column, long at, long clear) {
    int x = Math.toIntExact(column.x());
    int z = Math.toIntExact(column.z());
    int height = Math.toIntExact(at);
    for (Formation.Side side : SIDES) {
      formation.face(x, z, height, side);
    }
    formation.column(x, z, height, Math.toIntExact(clear));
  }

  private void seal(Position column, long from, long to) {
    if (from <= to) {
      formation.seal(
          Math.toIntExact(column.x()),
          Math.toIntExact(column.z()),
          Math.toIntExact(from),
          Math.toIntExact(to));
    }
  }

  /// Marks each run of cells that the solve holds: those the lock sets, and those it empties of a
  /// block that was there. A cell that was empty before the lock needs no mark, since an earthwork
  /// takes water that runs into such a cell as its own.
  private void spill(Position column, long from, long to) {
    long start = from;
    for (long y = from; y <= to + 1; y++) {
      var at = new Position(column.x(), y, column.z());
      if (y <= to && held(at)) {
        continue;
      }
      if (start < y) {
        formation.spill(
            Math.toIntExact(column.x()),
            Math.toIntExact(column.z()),
            Math.toIntExact(start),
            Math.toIntExact(y - 1));
      }
      start = y + 1;
    }
  }

  private boolean held(Position at) {
    return plan.cells().containsKey(at)
        || emptied.contains(at)
            && StructureBlocks.block(design.world(), at)
                .map(BlockState::block)
                .filter(block -> !SupportBlocks.AIR.contains(block))
                .isPresent();
  }
}
