package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// The line a host element keeps, as a structure that carries or crosses it reads it. The README's
/// "API for other extensions" states the rules this follows.
///
/// @param corners the written corners, with their heights
/// @param line the corners laid in plan
/// @param stations one cell for each station, in station order, at its surface height
/// @param roadway one cell for each column under the deck, at its surface height, in order of x and
///   then z
record HostLine(
    List<Position> corners, Line line, List<Position> stations, List<Position> roadway) {
  private static final Name LINE = new Name("line");
  private static final Name RADIUS = new Name("radius");
  private static final Name WIDTH = new Name("width");

  HostLine {
    corners = List.copyOf(corners);
    stations = List.copyOf(stations);
    roadway = List.copyOf(roadway);
  }

  /// A host that cannot be read, with the reason in plain words. The caller locates it on its own
  /// member that names the host.
  static final class Refusal extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private Refusal(String reason) {
      super(reason);
    }
  }

  /// Reads the host that the solve's target names. The target's kind declares a digest read of that
  /// member, so that its solve follows the host's and goes stale with it.
  ///
  /// @throws Refusal when the named element cannot be read as a host
  static HostLine read(Problem problem, Name host) {
    return read(problem.named(host));
  }

  /// @throws Refusal when the element cannot be read as a host
  static HostLine read(Element host) {
    List<Position> corners = corners(host);
    List<Long> radii = radii(host, corners.size());
    long width = width(host);

    Line line;
    List<Path.Cell> walk;
    List<Path.BandCell> band;
    try {
      line = new Line(corners, radii);
      walk = line.stations();
      band = line.cells(width);
    } catch (IllegalArgumentException unfit) {
      throw refusal(host, "has a line that cannot be laid: " + unfit.getMessage());
    }

    List<Position> stations = stations(host, corners, radii, walk);
    return new HostLine(corners, line, stations, roadway(band, stations));
  }

  private static List<Position> corners(Element host) {
    List<Position> corners;
    try {
      corners = host.positions(LINE);
    } catch (IllegalArgumentException | IllegalStateException absent) {
      throw refusal(host, "has no line");
    }

    if (corners.size() < 2) {
      throw refusal(host, "has a line of fewer than two corners");
    }
    return corners;
  }

  /// The radius at every corner, 0 at both ends. A host that leaves `radius` out has sharp corners.
  private static List<Long> radii(Element host, int corners) {
    List<Long> inner;
    try {
      inner = host.integers(RADIUS);
    } catch (IllegalStateException omitted) {
      inner = Collections.nCopies(corners - 2, 0L);
    } catch (IllegalArgumentException undeclared) {
      throw refusal(host, "has no radius member");
    }

    if (inner.size() != corners - 2) {
      throw refusal(host, "needs one radius for each inner corner of its line");
    }
    var radii = new ArrayList<Long>();
    radii.add(0L);
    radii.addAll(inner);
    radii.add(0L);
    return radii;
  }

  private static long width(Element host) {
    long width;
    try {
      width = host.integer(WIDTH);
    } catch (IllegalArgumentException | IllegalStateException absent) {
      throw refusal(host, "has no width");
    }

    if (width < 1 || width % 2 == 0) {
      throw refusal(host, "needs an odd width of at least 1, not " + width);
    }
    return width;
  }

  /// Gives every station its height. The ends and the corners the line passes through lie on
  /// stations, and the height changes evenly between them. An arc and the legs beside it are level,
  /// so a rounded corner needs no station of its own.
  private static List<Position> stations(
      Element host, List<Position> corners, List<Long> radii, List<Path.Cell> walk) {
    var heights = new long[walk.size()];
    Position from = corners.getFirst();
    int start = 0;

    for (int i = 1; i < corners.size(); i++) {
      Position corner = corners.get(i);
      if (i < corners.size() - 1 && curves(corners, radii, i)) {
        requireLevel(host, corners, i);
        continue;
      }

      int end = i == corners.size() - 1 ? walk.size() - 1 : station(host, walk, corner, start);
      for (int station = start; station <= end; station++) {
        heights[station] = height(from.y(), corner.y(), station - start, end - start);
      }
      from = corner;
      start = end;
    }

    var stations = new ArrayList<Position>(walk.size());
    for (int station = 0; station < walk.size(); station++) {
      Position at = walk.get(station).at();
      stations.add(new Position(at.x(), heights[station], at.z()));
    }
    return stations;
  }

  /// Whether the line turns in an arc at an inner corner.
  private static boolean curves(List<Position> corners, List<Long> radii, int i) {
    Position before = corners.get(i - 1);
    Position at = corners.get(i);
    Position after = corners.get(i + 1);
    long cross =
        (at.x() - before.x()) * (after.z() - at.z()) - (at.z() - before.z()) * (after.x() - at.x());
    return radii.get(i) > 0 && cross != 0;
  }

  private static void requireLevel(Element host, List<Position> corners, int i) {
    long height = corners.get(i).y();
    if (corners.get(i - 1).y() != height || corners.get(i + 1).y() != height) {
      throw refusal(host, "both curves and climbs at corner " + (i + 1) + " of its line");
    }
  }

  /// The first station at or after `start` in a corner's column.
  private static int station(Element host, List<Path.Cell> walk, Position corner, int start) {
    for (int station = start; station < walk.size(); station++) {
      Position at = walk.get(station).at();
      if (at.x() == corner.x() && at.z() == corner.z()) {
        return station;
      }
    }
    throw refusal(host, "has a line that misses its corner at " + corner.x() + ", " + corner.z());
  }

  /// The height `step` stations into a run of `run` stations, rounded to a whole block with halves
  /// going up.
  private static long height(long from, long to, long step, long run) {
    if (run == 0) {
      return to;
    }
    return from + Math.floorDiv(2 * (to - from) * step + run, 2 * run);
  }

  /// Gives each column of the deck the height of the station nearest to it in plan, the earlier one
  /// when two are as near.
  private static List<Position> roadway(List<Path.BandCell> band, List<Position> stations) {
    var firstStations = new HashMap<Position, Integer>();
    for (int station = 0; station < stations.size(); station++) {
      Position at = stations.get(station);
      firstStations.putIfAbsent(new Position(at.x(), 0, at.z()), station);
    }

    return band.stream()
        .map(Path.BandCell::at)
        .sorted(Comparator.comparingLong(Position::x).thenComparingLong(Position::z))
        .map(column -> onSurface(column, stations.get(nearest(column, firstStations))))
        .toList();
  }

  private static Position onSurface(Position column, Position station) {
    return new Position(column.x(), station.y(), column.z());
  }

  /// Looks at the square rings around a column, nearest first, until no farther ring can hold a
  /// nearer station.
  private static int nearest(Position column, Map<Position, Integer> firstStations) {
    long best = Long.MAX_VALUE;
    int nearest = 0;
    for (long ring = 0; ring * ring <= best; ring++) {
      for (long dx = -ring; dx <= ring; dx++) {
        long step = Math.abs(dx) == ring ? 1 : 2 * ring;
        for (long dz = -ring; dz <= ring; dz += step) {
          Integer station = firstStations.get(new Position(column.x() + dx, 0, column.z() + dz));
          if (station == null) {
            continue;
          }

          long distance = dx * dx + dz * dz;
          if (distance < best || (distance == best && station < nearest)) {
            best = distance;
            nearest = station;
          }
        }
      }
    }
    return nearest;
  }

  private static Refusal refusal(Element host, String problem) {
    return new Refusal("The element " + host.name().text() + " " + problem + ".");
  }
}
