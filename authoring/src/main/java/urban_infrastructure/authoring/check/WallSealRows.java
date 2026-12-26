package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.beside;
import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The rows of a wall that holds water: those of any wall, and two on what holds the water. Both
/// read the finished cells and the snapshot, and take from [CheckMembers.Seal] the level, the
/// columns past the ends, the cells there that others answer for and which blocks seal.
final class WallSealRows {
  static final List<CheckRow> ROWS =
      Stream.concat(
              WallRows.ROWS.stream(),
              Stream.of(
                  new CheckRow(
                      "sealed_face",
                      "Every column under the top of the wall is a block that holds water back from"
                          + " its lowest to the level the wall holds, with ground under it, and each"
                          + " column shares a face with the next.",
                      WallSealRows::leaking),
                  new CheckRow(
                      "ends_tied",
                      "Past each end, water that comes in from the front cannot get behind the wall"
                          + " at or under the level it holds.",
                      WallSealRows::untied)))
          .toList();

  private WallSealRows() {}

  private static List<Position> leaking(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    if (wall == null || wall.seal().isEmpty()) {
      return failing;
    }
    CheckMembers.Seal seal = wall.seal().get();
    var columns = new LinkedHashSet<Position>();
    wall.stations().forEach(station -> columns.addAll(station.columns()));
    Map<Position, Long> lowest = lowest(cells);
    for (Position column : columns) {
      Long bottom = lowest.get(column);
      if (bottom == null) {
        failing.add(up(column, seal.level()));
        continue;
      }
      for (long y = bottom; y <= seal.level(); y++) {
        Position at = up(column, y);
        LoweredCell cell = cells.set().get(at);
        if (cell == null || !seal.seals().test(cell.state())) {
          failing.add(at);
        }
      }
      long low = bottom - 1;
      for (Position next : beside(column)) {
        low = Math.min(low, lowest.getOrDefault(next, bottom));
      }
      for (long y = low; y < bottom && y <= seal.level(); y++) {
        if (!tight(cells, seal, up(column, y))) {
          failing.add(up(column, y));
        }
      }
    }
    apart(columns).forEach(column -> failing.add(up(column, seal.level())));
    return failing;
  }

  private static List<Position> untied(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    if (wall == null || wall.seal().isEmpty()) {
      return failing;
    }
    CheckMembers.Seal seal = wall.seal().get();
    Map<Position, Long> lowest = lowest(cells);
    for (boolean start : new boolean[] {true, false}) {
      var ties = seal.ties().stream().filter(tie -> tie.start() == start).toList();
      var bottom = ties.stream().map(tie -> lowest.get(tie.inside())).toList();
      if (bottom.contains(null)) {
        ties.forEach(tie -> failing.add(up(tie.beyond(), seal.level())));
        continue;
      }
      long low = bottom.stream().mapToLong(Long::longValue).min().orElse(seal.level());
      failing.addAll(
          EndWater.around(
              ties,
              seal.rows(),
              low,
              seal.level(),
              at -> seal.followed().contains(at) || tight(cells, seal, at)));
    }
    return failing;
  }

  /// The height of the lowest block of the wall in each column, by the column at height 0.
  private static Map<Position, Long> lowest(CheckCells cells) {
    var lowest = new HashMap<Position, Long>();
    for (Position at : cells.set().keySet()) {
      if (cells.wall(at)) {
        lowest.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
      }
    }
    return lowest;
  }

  /// The columns that no chain of shared sides joins to the first.
  private static Set<Position> apart(Set<Position> columns) {
    var apart = new HashSet<>(columns);
    var next = new ArrayList<Position>();
    columns.stream().findFirst().ifPresent(next::add);
    next.forEach(apart::remove);
    for (int i = 0; i < next.size(); i++) {
      for (Position side : beside(next.get(i))) {
        if (apart.remove(side)) {
          next.add(side);
        }
      }
    }
    return apart;
  }

  /// Whether water gets no further at a cell once the wall is built: it holds a block that seals
  /// and is no part of a tree or plant, or natural ground that falls and rests on something.
  private static boolean tight(CheckCells cells, CheckMembers.Seal seal, Position at) {
    Optional<BlockState> held = finished(cells, at);
    if (held.isEmpty() || CheckCells.plant(held.get())) {
      return false;
    }
    if (seal.seals().test(held.get())) {
      return true;
    }
    Position under = at;
    while (finished(cells, under).filter(state -> loose(cells, seal, state)).isPresent()) {
      under = up(under, -1);
    }
    return !under.equals(at)
        && finished(cells, under)
            .filter(below -> !CheckCells.air(below) && !below.block().equals("minecraft:water"))
            .isPresent();
  }

  /// Whether a block is natural ground that falls.
  private static boolean loose(CheckCells cells, CheckMembers.Seal seal, BlockState state) {
    return seal.falls().test(state) && cells.request().world().natural().test(state.block());
  }

  private static Optional<BlockState> finished(CheckCells cells, Position at) {
    LoweredCell cell = cells.set().get(at);
    if (cell != null) {
      return Optional.of(cell.state());
    }
    return cells.removed().contains(at) ? Optional.empty() : cells.block(at);
  }
}
