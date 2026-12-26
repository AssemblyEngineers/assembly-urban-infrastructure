package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.faces;
import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckMembers.Bearing;

/// The rows that only a wall has. Each compares the finished cells with what the type and the wall
/// ask, as [CheckMembers.Wall] gives it.
final class WallRows {
  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "wall_unbroken",
              "Every column under the top of the wall is whole from the top down to its lowest"
                  + " block, and reaches down to the tops of the stations beside it.",
              WallRows::broken),
          new CheckRow(
              "wall_courses",
              "Every column under the top of the wall has the fewest courses of its type.",
              WallRows::shallow),
          new CheckRow(
              "wall_returns",
              "Where the ground behind an end of the wall is below its top, the wall turns back"
                  + " there as far as it says.",
              WallRows::open),
          new CheckRow(
              "wall_top_continuous",
              "The top steps by no more than max_step from a station to the next.",
              WallRows::stepped),
          new CheckRow(
              "footing_on_bearing",
              "Every column of the wall, its footing and returns included, stands on what its type"
                  + " asks.",
              WallRows::unfounded),
          new CheckRow(
              "no_hanging_cell",
              "No cell of the structure hangs: each column of the wall stands on a block, and every"
                  + " other part is joined to the ground.",
              WallRows::hanging),
          new CheckRow(
              "supports_reach_bearing",
              "Every column of a support that stands on the ground reaches its bearing with no gap"
                  + " under it, and every cap is held.",
              CheckSupports::unsupported),
          CheckSupports.KEPT_SIZE);

  private WallRows() {}

  private static List<Position> broken(CheckCells cells) {
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    return wall == null ? List.of() : broken(wall, filled(cells));
  }

  /// As `wall_unbroken` asks, of a wall whose cells are given by column.
  static List<Position> broken(CheckMembers.Wall wall, Map<Position, NavigableSet<Long>> columns) {
    var failing = new ArrayList<Position>();
    List<CheckMembers.Station> stations = wall.stations();
    for (int k = 0; k < stations.size(); k++) {
      for (Position column : stations.get(k).columns()) {
        long top = stations.get(k).top(column);
        NavigableSet<Long> heights = columns.get(column);
        if (heights == null || !heights.contains(top)) {
          failing.add(at(column, top));
          continue;
        }
        long low = lowest(heights, top);
        if (heights.first() < low) {
          failing.add(at(column, low - 1));
        }
        if (k > 0 && low > stations.get(k - 1).top()
            || k + 1 < stations.size() && low > stations.get(k + 1).top()) {
          failing.add(at(column, low));
        }
      }
    }
    return failing;
  }

  private static List<Position> shallow(CheckCells cells) {
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    return wall == null ? List.of() : shallow(wall, filled(cells));
  }

  /// As `wall_courses` asks, of a wall whose cells are given by column.
  static List<Position> shallow(CheckMembers.Wall wall, Map<Position, NavigableSet<Long>> columns) {
    var failing = new ArrayList<Position>();
    for (CheckMembers.Station station : wall.stations()) {
      for (Position column : station.columns()) {
        NavigableSet<Long> heights = columns.get(column);
        long top = station.top(column);
        if (heights != null && heights.contains(top)) {
          long low = lowest(heights, top);
          if (top - low + 1 < wall.leastCourses()) {
            failing.add(at(column, low));
          }
        }
      }
    }
    return failing;
  }

  private static List<Position> open(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    if (wall == null) {
      return failing;
    }
    for (CheckMembers.End end : wall.ends()) {
      if (groundAtOrAbove(cells, end.behind())) {
        continue;
      }
      end.returns().stream()
          .filter(at -> !cells.wall(at) && !groundAtOrAbove(cells, at))
          .forEach(failing::add);
    }
    return failing;
  }

  private static boolean groundAtOrAbove(CheckCells cells, Position from) {
    long highest = cells.request().declared().max().y();
    for (long y = from.y(); y <= highest; y++) {
      if (CheckSupports.onGround(cells, new Position(from.x(), y, from.z()))) {
        return true;
      }
    }
    return false;
  }

  private static List<Position> stepped(CheckCells cells) {
    var failing = new ArrayList<Position>();
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    if (wall == null) {
      return failing;
    }
    List<CheckMembers.Station> stations = wall.stations();
    for (int k = 1; k < stations.size(); k++) {
      long top = stations.get(k).top();
      if (Math.abs(top - stations.get(k - 1).top()) > wall.maxStep()) {
        stations.get(k).columns().forEach(column -> failing.add(at(column, top)));
      }
    }
    return failing;
  }

  private static List<Position> unfounded(CheckCells cells) {
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    return wall == null ? List.of() : unfounded(cells, wall, columns(cells));
  }

  /// As `footing_on_bearing` asks, of a wall whose cells are given by column.
  static List<Position> unfounded(
      CheckCells cells, CheckMembers.Wall wall, Map<Position, NavigableSet<Long>> columns) {
    var failing = new ArrayList<Position>();
    Bearing bearing = wall.bearing();
    for (Position lowest : bottoms(wall, columns)) {
      boolean stands =
          bearing == Bearing.NONE
              ? CheckSupports.onGround(cells, under(cells, lowest))
              : CheckSupports.grounded(cells, lowest, bearing);
      if (!stands) {
        failing.add(lowest);
      }
    }
    return failing;
  }

  private static List<Position> hanging(CheckCells cells) {
    var failing = new LinkedHashSet<Position>();
    CheckMembers.Wall wall = cells.members().wall().orElse(null);
    if (wall == null) {
      return List.of();
    }
    for (Position lowest : bottoms(wall, columns(cells))) {
      Position below = up(lowest, -1);
      if (!cells.whole(below) && !CheckSupports.onGround(cells, below)) {
        failing.add(lowest);
      }
    }

    var reached = new HashSet<Position>();
    var next = new ArrayList<Position>();
    for (Position at : cells.set().keySet()) {
      Position below = up(at, -1);
      if (!cells.whole(below) && CheckSupports.onGround(cells, below) && reached.add(at)) {
        next.add(at);
      }
    }
    for (int i = 0; i < next.size(); i++) {
      for (Position face : faces(next.get(i))) {
        if (cells.whole(face) && reached.add(face)) {
          next.add(face);
        }
      }
    }
    cells.set().keySet().stream().filter(at -> !reached.contains(at)).forEach(failing::add);
    return List.copyOf(failing);
  }

  /// The lowest cell of each run of the wall's cells in each column, but for a run that is all
  /// coping which overhangs. Such a run needs no ground under it, and `no_hanging_cell` holds it to
  /// the rest of the wall by its faces.
  private static List<Position> bottoms(
      CheckMembers.Wall wall, Map<Position, NavigableSet<Long>> columns) {
    var bottoms = new ArrayList<Position>();
    columns.forEach((column, heights) -> {
      for (long height : heights) {
        if (!heights.contains(height - 1) && !overhang(wall, heights, column, height)) {
          bottoms.add(at(column, height));
        }
      }
    });
    return bottoms;
  }

  /// Whether every cell of the run of a column up from one of its heights is where coping goes.
  private static boolean overhang(
      CheckMembers.Wall wall, Set<Long> heights, Position column, long from) {
    for (long height = from; heights.contains(height); height++) {
      if (!coping(wall, column, height)) {
        return false;
      }
    }
    return true;
  }

  /// Whether a cell is where coping goes: directly over the top of a station in one of the columns
  /// that its coping reaches, or over that of a return, within `coping_out` of it. Beside a bend
  /// the columns that a station's coping reaches need not be next to those under its top.
  private static boolean coping(CheckMembers.Wall wall, Position column, long height) {
    if (!wall.coping()) {
      return false;
    }
    long out = wall.copingOut();
    for (CheckMembers.Station station : wall.stations()) {
      if (station.top(column) + 1 == height && station.coped().contains(column)) {
        return true;
      }
    }
    return wall.ends().stream()
        .flatMap(end -> end.returns().stream())
        .anyMatch(at -> at.y() + 1 == height && within(column, at, out));
  }

  private static boolean within(Position column, Position beside, long out) {
    return Math.abs(column.x() - beside.x()) <= out && Math.abs(column.z() - beside.z()) <= out;
  }

  /// The heights of the wall's own cells in each column, by the column at height 0.
  private static Map<Position, NavigableSet<Long>> columns(CheckCells cells) {
    return columns(cells, cells::wall);
  }

  /// As [#columns], with the cells of the buttresses, which stand in for the wall where one takes a
  /// cell of it, as beside a bend.
  private static Map<Position, NavigableSet<Long>> filled(CheckCells cells) {
    return columns(cells, at -> cells.wall(at) || cells.support(at).isPresent());
  }

  static Map<Position, NavigableSet<Long>> columns(CheckCells cells, Predicate<Position> counted) {
    var columns = new HashMap<Position, NavigableSet<Long>>();
    for (Position at : cells.set().keySet()) {
      if (counted.test(at)) {
        columns.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new TreeSet<>()).add(at.y());
      }
    }
    return columns;
  }

  /// The lowest height of the unbroken run of a column down from one of its heights.
  private static long lowest(Set<Long> heights, long from) {
    long low = from;
    while (heights.contains(low - 1)) {
      low--;
    }
    return low;
  }

  /// The first block under a cell that is no cell of the whole.
  private static Position under(CheckCells cells, Position at) {
    Position under = up(at, -1);
    while (cells.whole(under)) {
      under = up(under, -1);
    }
    return under;
  }

  private static Position at(Position column, long height) {
    return new Position(column.x(), height, column.z());
  }
}
