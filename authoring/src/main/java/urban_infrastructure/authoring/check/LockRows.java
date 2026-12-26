package urban_infrastructure.authoring.check;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The rows of a lock, on the cells as they are once it is built. A lock writes water, so these
/// stand in place of the row that no water changes: the water that it changes is the stated one.
final class LockRows {
  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "chamber_closed",
              "Water in the chamber up to the upper level gets out nowhere but through an open gate.",
              LockRows::leaving),
          new CheckRow(
              "upper_gate_seals",
              "Every cell of the upper gate's opening holds water back.",
              cells -> openCells(cells, true)),
          new CheckRow(
              "lower_gate_seals",
              "Every cell of the lower gate's opening holds water back.",
              cells -> openCells(cells, false)),
          new CheckRow(
              "waters_apart",
              "The upper water cannot get to the chamber or past the lower gate, but through a gate"
                  + " slot.",
              LockRows::around),
          new CheckRow(
              "water_as_stated",
              "The water that changes is the water the lock states: in the chamber and in open"
                  + " gates, and what its own blocks take the place of.",
              LockRows::unstated));

  /// How far under the chamber's floor the upper water is followed.
  private static final long DEPTH = 64;

  private LockRows() {}

  private static List<Position> leaving(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckLock lock = cells.members().lock().orElse(null);
    if (lock == null) {
      return failing;
    }
    var openings = new HashSet<Position>();
    if (lock.open()) {
      openings.addAll(lock.upperOpening());
      openings.addAll(lock.lowerOpening());
    }
    var next = new ArrayList<Position>();
    for (Position column : lock.chamber()) {
      if (!holds(cells, lock, up(column, lock.floor()))) {
        failing.add(up(column, lock.floor()));
      }
      for (long y = lock.floor() + 1; y <= lock.level(); y++) {
        next.add(up(column, y));
      }
    }
    var reached = new HashSet<>(next);
    for (int i = 0; i < next.size(); i++) {
      for (Position at : onward(next.get(i))) {
        if (at.y() <= lock.floor() || holds(cells, lock, at) || openings.contains(at)) {
          continue;
        }
        if (!lock.chamber().contains(column(at))) {
          failing.add(at);
        } else if (reached.add(at)) {
          next.add(at);
        }
      }
    }
    return failing;
  }

  private static List<Position> openCells(CheckCells cells, boolean upper) {
    var failing = new ArrayList<Position>();
    CheckLock lock = cells.members().lock().orElse(null);
    if (lock == null || lock.open()) {
      return failing;
    }
    for (Position at : upper ? lock.upperOpening() : lock.lowerOpening()) {
      if (!holds(cells, lock, at)) {
        failing.add(at);
      }
    }
    return failing;
  }

  private static List<Position> around(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckLock lock = cells.members().lock().orElse(null);
    if (lock == null) {
      return failing;
    }
    var slots = new HashSet<>(lock.upperOpening());
    slots.addAll(lock.lowerOpening());
    var next = new ArrayList<>(lock.upstream());
    var reached = new HashSet<>(next);
    for (int i = 0; i < next.size(); i++) {
      for (Position at : onward(next.get(i))) {
        Position column = column(at);
        if (!lock.around().contains(column)
            || at.y() < lock.floor() - DEPTH
            || slots.contains(at)
            || !lock.planned().test(at) && holds(cells, lock, at)
            || !reached.add(at)) {
          continue;
        }
        if (lock.chamber().contains(column) || lock.downstream().contains(column)) {
          failing.add(at);
        } else {
          next.add(at);
        }
      }
    }
    return failing;
  }

  private static List<Position> unstated(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckLock lock = cells.members().lock().orElse(null);
    if (lock == null) {
      return failing;
    }
    for (Position at : lock.water()) {
      if (finished(cells, at).filter(LockRows::source).isEmpty()) {
        failing.add(at);
      }
    }
    Set<Position> touched = cells.touched();
    for (Position at : touched) {
      boolean was = cells.block(at).filter(CheckCells::holdsWater).isPresent();
      boolean is = finished(cells, at).filter(CheckCells::holdsWater).isPresent();
      if (is && !was && !lock.water().contains(at)) {
        failing.add(at);
      }
      if (was && !is && !lock.columns().contains(column(at)) && !cells.givesBack(at)) {
        failing.add(at);
      }
    }
    return failing;
  }

  private static Optional<BlockState> finished(CheckCells cells, Position at) {
    LoweredCell set = cells.set().get(at);
    if (set != null) {
      return Optional.of(set.state());
    }
    return cells.removed().contains(at) ? Optional.empty() : cells.block(at);
  }

  private static boolean holds(CheckCells cells, CheckLock lock, Position at) {
    return finished(cells, at).filter(lock.seals()).isPresent();
  }

  private static boolean source(BlockState state) {
    return state.block().equals("minecraft:water") && state.property("level", "0").equals("0");
  }

  /// Where water goes from a cell: to its four sides and down.
  private static List<Position> onward(Position at) {
    return List.of(
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1),
        new Position(at.x(), at.y() - 1, at.z()));
  }

  private static Position up(Position column, long y) {
    return new Position(column.x(), y, column.z());
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }
}
