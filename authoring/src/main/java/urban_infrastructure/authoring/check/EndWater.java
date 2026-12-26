package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;

/// How water would get past one end of a wall that holds water. It is followed through the columns
/// that the wall would take if its line went on a few blocks: in from those of its front, across
/// their sides and down, never up. The end is tied where the water cannot get to those of its back
/// at or under the level. A cell that the wall itself sets past its end stops no water, since water
/// goes round a return or the like, and none comes in from one.
public final class EndWater {
  private EndWater() {}

  /// The columns past one end of a wall, each at height 0.
  ///
  /// @param inside the columns at that end of the wall itself
  /// @param columns each column past the end with how many blocks past it that it is
  /// @param front those of them that the line of the wall's front goes on to
  /// @param back those that the line of its back goes on to
  public record End(
      Set<Position> inside,
      Map<Position, Integer> columns,
      Set<Position> front,
      Set<Position> back) {
    /// Copies the sets and the map, in their order.
    public End {
      inside = Collections.unmodifiableSet(new LinkedHashSet<>(inside));
      columns = Collections.unmodifiableMap(new LinkedHashMap<>(columns));
      front = Collections.unmodifiableSet(new LinkedHashSet<>(front));
      back = Collections.unmodifiableSet(new LinkedHashSet<>(back));
    }
  }

  /// The cells past an end that the water comes to on its way behind the wall, none where the end
  /// is tied.
  ///
  /// @param bottom the lowest height that is judged
  /// @param level the height of the highest block of water
  /// @param own whether the wall sets a cell
  /// @param tight whether water gets no further at a cell that the wall does not set
  /// @return the cells that the wall does not set, nearest it first, then by height, x and z
  public static List<Position> around(
      End end, long bottom, long level, Predicate<Position> own, Predicate<Position> tight) {
    var next = new ArrayList<Position>();
    for (Position column : end.front()) {
      for (long y = bottom; y <= level; y++) {
        if (!own.test(up(column, y))) {
          next.add(up(column, y));
        }
      }
    }

    var reached = new LinkedHashSet<Position>();
    boolean behind = false;
    for (int i = 0; i < next.size(); i++) {
      Position at = next.get(i);
      var column = new Position(at.x(), 0, at.z());
      if (!end.columns().containsKey(column)
          || at.y() < bottom
          || !own.test(at) && tight.test(at)
          || !reached.add(at)) {
        continue;
      }
      behind |= end.back().contains(column);
      next.add(new Position(at.x() - 1, at.y(), at.z()));
      next.add(new Position(at.x() + 1, at.y(), at.z()));
      next.add(new Position(at.x(), at.y(), at.z() - 1));
      next.add(new Position(at.x(), at.y(), at.z() + 1));
      next.add(up(at, -1));
    }
    return behind
        ? reached.stream().filter(own.negate()).sorted(nearestFirst(end)).toList()
        : List.of();
  }

  private static Comparator<Position> nearestFirst(End end) {
    return Comparator.<Position>comparingInt(
            at -> end.columns().get(new Position(at.x(), 0, at.z())))
        .thenComparingLong(Position::y)
        .thenComparingLong(Position::x)
        .thenComparingLong(Position::z);
  }
}
