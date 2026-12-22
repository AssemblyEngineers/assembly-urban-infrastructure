package fixture.road.authoring;

import earthworks.authoring.Line;
import fixture.road.Profile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// A design laid into stations that the deck can be built from, with a height for every station.
///
/// The deck is one sweep, and a sweep gives a column the height of one of the stations beside it.
/// Each rule below keeps those stations at one height, or in a straight row along x or z, so that
/// every column of the deck has one surface cell.
///
/// @param design the checked members
/// @param cornerStations the station of each corner, -1 for a rounded one
/// @param stations one cell for each station at its surface height
/// @param columns the line's plan band, the columns under the deck, at y 0
record Course(
    Design design, int[] cornerStations, List<Position> stations, List<Position> columns) {
  /// The most a run may rise in this many stations is one block.
  private static final long STATIONS_PER_BLOCK = 6;

  static Course lay(Design design, Box bounds) {
    Line line = line(design);
    List<Path.Cell> walk = walk(design, line);
    int[] cornerStations = Profile.cornerStations(design.corners(), design.radii(), walk);
    int folded = Profile.folded(cornerStations);
    if (folded >= 0) {
      throw design.refuse(folded, "The line folds back on itself at corner " + (folded + 1) + ".");
    }

    List<Position> columns = columns(design, line, bounds);
    checkCurves(design);
    checkGrades(design, cornerStations);

    long[] heights = Profile.heights(design.corners(), cornerStations, walk.size());
    var stations = new ArrayList<Position>(walk.size());
    for (int station = 0; station < walk.size(); station++) {
      Position at = walk.get(station).at();
      stations.add(new Position(at.x(), heights[station], at.z()));
    }

    var course = new Course(design, cornerStations, List.copyOf(stations), columns);
    course.checkTurns();
    course.checkReturns();
    return course;
  }

  /// Lays the line in plan, naming `radius` when the same corners could be laid sharp.
  private static Line line(Design design) {
    try {
      return new Line(design.corners(), design.radii());
    } catch (IllegalArgumentException unfit) {
      String reason = "The road's line cannot be laid: " + unfit.getMessage() + ".";
      try {
        Line.sharp(design.corners());
      } catch (IllegalArgumentException alsoUnfit) {
        throw new Refusal(reason, design.around(0, design.corners().size() - 1), design.line());
      }
      throw design.refuseRadius("A radius is too large for the legs beside its corner.");
    }
  }

  /// The cells of the line. A fold too deep is only found on walking them, after the line is laid.
  private static List<Path.Cell> walk(Design design, Line line) {
    try {
      return line.stations();
    } catch (IllegalArgumentException unfit) {
      throw new Refusal(
          "The road's line cannot be laid: " + unfit.getMessage() + ".",
          design.around(0, design.corners().size() - 1),
          design.line());
    }
  }

  private static List<Position> columns(Design design, Line line, Box bounds) {
    List<Position> columns;
    try {
      columns = line.cells(design.width()).stream().map(Path.BandCell::at).toList();
    } catch (IllegalArgumentException unfit) {
      throw design.refuseWidth(
          "A deck this wide cannot be laid along the line.",
          design.around(0, design.corners().size() - 1));
    }

    for (Position column : columns) {
      var cell = new Position(column.x(), bounds.min().y(), column.z());
      if (!Design.contains(bounds, cell)) {
        throw design.refuseWidth(
            "The deck leaves the site at " + column.x() + ", " + column.z() + ".",
            new Box(cell, new Position(column.x(), bounds.max().y(), column.z())));
      }
    }
    return columns;
  }

  /// A stretch that both curves and climbs is not supported.
  private static void checkCurves(Design design) {
    List<Position> corners = design.corners();
    for (int i = 1; i < corners.size() - 1; i++) {
      if (!Profile.curves(corners, design.radii(), i)) {
        continue;
      }

      long height = corners.get(i).y();
      if (corners.get(i - 1).y() != height || corners.get(i + 1).y() != height) {
        throw design.refuse(
            i,
            "The road both curves and climbs at corner "
                + (i + 1)
                + ", which is not supported yet. Give that corner and the ones either side of it"
                + " one height.");
      }
    }
  }

  private static void checkGrades(Design design, int[] cornerStations) {
    List<Position> corners = design.corners();
    int from = 0;
    for (int to = 1; to < corners.size(); to++) {
      if (cornerStations[to] < 0) {
        continue;
      }

      Position low = corners.get(from);
      Position high = corners.get(to);
      long rise = Math.abs(high.y() - low.y());
      long run = cornerStations[to] - cornerStations[from];
      String name = "The run from corner " + (from + 1) + " to corner " + (to + 1);
      if (rise * STATIONS_PER_BLOCK > run) {
        throw design.refuseRun(
            from,
            to,
            name
                + " climbs "
                + rise
                + " blocks in "
                + run
                + ", steeper than 1 in "
                + STATIONS_PER_BLOCK
                + ".");
      }
      if (rise != 0 && low.x() != high.x() && low.z() != high.z()) {
        throw design.refuseRun(
            from,
            to,
            name
                + " climbs on a slant, which is not supported yet. Run a climb along x or along z.");
      }
      from = to;
    }
  }

  /// Around a sharp turn the deck's lines share columns or leave pockets between them, which the
  /// sweep fills at the height of each station beside it. So no climb comes within half the deck
  /// width of a sharp turn. The legs beside a rounded corner are level already, and a climb may
  /// start where they end.
  private void checkTurns() {
    List<Position> corners = design.corners();
    for (int i = 1; i < corners.size() - 1; i++) {
      if (Profile.turn(corners, i) == 0 || Profile.curves(corners, design.radii(), i)) {
        continue;
      }

      long half = design.width() / 2;
      if (climbsWithin(cornerStations[i] - half, cornerStations[i] + half)) {
        throw design.refuse(
            i,
            "The road climbs too close to the turn at corner "
                + (i + 1)
                + ". Keep it level for "
                + half
                + " blocks on each side of the turn.");
      }
    }
  }

  /// Whether a climbing run covers any step between two stations.
  private boolean climbsWithin(long first, long last) {
    List<Position> corners = design.corners();
    int from = 0;
    for (int to = 1; to < corners.size(); to++) {
      if (cornerStations[to] < 0) {
        continue;
      }

      boolean climbs = corners.get(from).y() != corners.get(to).y();
      if (climbs && cornerStations[from] < last && cornerStations[to] > first) {
        return true;
      }
      from = to;
    }
    return false;
  }

  /// Refuses a road that comes back within its width of itself at another height. Two stations have
  /// doubled back when the walk between them is longer than the steps between their columns.
  private void checkReturns() {
    var seen = new HashMap<Position, List<Integer>>();
    for (int station = 0; station < stations.size(); station++) {
      Position at = stations.get(station);
      checkReturn(seen, station);
      seen.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new ArrayList<>()).add(station);
    }
  }

  private void checkReturn(Map<Position, List<Integer>> seen, int station) {
    Position at = stations.get(station);
    long width = design.width();
    for (long dx = -width; dx <= width; dx++) {
      for (long dz = -width; dz <= width; dz++) {
        for (int earlier :
            seen.getOrDefault(new Position(at.x() + dx, 0, at.z() + dz), List.of())) {
          Position other = stations.get(earlier);
          if (other.y() != at.y() && station - earlier > Math.abs(dx) + Math.abs(dz)) {
            throw new Refusal(
                "The road comes back within its width of itself at another height, at "
                    + at.x()
                    + ", "
                    + at.z()
                    + ".",
                between(other, at),
                design.line());
          }
        }
      }
    }
  }

  private static Box between(Position one, Position other) {
    return new Box(
        new Position(
            Math.min(one.x(), other.x()),
            Math.min(one.y(), other.y()),
            Math.min(one.z(), other.z())),
        new Position(
            Math.max(one.x(), other.x()),
            Math.max(one.y(), other.y()),
            Math.max(one.z(), other.z())));
  }

  /// The station each column of the deck belongs to: the nearest in plan, the earlier one when two
  /// are as near.
  int stationOf(Position column, Map<Position, Integer> firstStations) {
    long best = Long.MAX_VALUE;
    int nearest = 0;
    for (long ring = 0; ring * ring <= best; ring++) {
      for (long dx = -ring; dx <= ring; dx++) {
        long step = Math.abs(dx) == ring ? 1 : 2 * ring;
        for (long dz = -ring; dz <= ring; dz += step) {
          Integer station = firstStations.get(new Position(column.x() + dx, 0, column.z() + dz));
          long distance = dx * dx + dz * dz;
          if (station != null && (distance < best || (distance == best && station < nearest))) {
            best = distance;
            nearest = station;
          }
        }
      }
    }
    return nearest;
  }

  /// The first station in each column the line passes through.
  Map<Position, Integer> firstStations() {
    var first = new HashMap<Position, Integer>();
    for (int station = 0; station < stations.size(); station++) {
      Position at = stations.get(station);
      first.putIfAbsent(new Position(at.x(), 0, at.z()), station);
    }
    return first;
  }
}
