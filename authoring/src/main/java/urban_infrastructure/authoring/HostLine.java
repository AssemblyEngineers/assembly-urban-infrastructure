package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// The line a host element keeps, as a structure that carries or crosses it reads it. The README's
/// "API for other extensions" states the rules this follows.
///
/// @param corners the written corners, with their heights
/// @param line the corners laid in plan
/// @param stations one cell for each station, in station order, at its surface height
/// @param roadway one cell for each column under the deck, at the height of the station nearest to
///   it, in order of x and then z. Where the line passes over itself a column still has one height,
///   so this does not say where the other deck is
record HostLine(
    List<Position> corners, Line line, List<Position> stations, List<Position> roadway) {
  private static final Name LINE = new Name("line");
  private static final Name RADIUS = new Name("radius");
  private static final Name WIDTH = new Name("width");

  /// The most corners a host's line may have. Each one the line passes through costs a walk of the
  /// line up to it.
  private static final int MAX_CORNERS = 1024;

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

  /// Reads the host that the solve's target names, refusing one that reaches outside the site
  /// before any of it is laid.
  ///
  /// The target's kind declares a digest read of the member that names the host, which orders the
  /// host's solve first. It does not make the target's saved solution stale: its solver saves the
  /// host's digest, and its lowerer compares it.
  ///
  /// @throws Refusal when the named element cannot be read as a host of this site
  static HostLine read(Problem problem, Name host) {
    Element element = problem.named(host);
    requireWithin(problem.bounds(), element);
    return read(element);
  }

  /// @throws Refusal when the element cannot be read as a host
  static HostLine read(Element host) {
    List<Position> corners = corners(host);
    List<Long> radii = radii(host, corners.size());
    long width = width(host);

    Line line;
    List<Path.Cell> walk;
    try {
      line = new Line(corners, radii);
      walk = line.stations();
    } catch (IllegalArgumentException unfit) {
      throw unlayable(host, unfit);
    }

    // The corners are checked first, since a line that folds back on itself says more than a deck
    // that cannot be laid along it.
    List<Position> stations = stations(host, corners, radii, walk);

    List<Path.BandCell> band;
    try {
      band = line.cells(width);
    } catch (IllegalArgumentException unfit) {
      throw refusal(
          host, "has a deck " + width + " wide that its line cannot carry: " + unfit.getMessage());
    }
    return new HostLine(corners, line, stations, roadway(band, stations));
  }

  /// Laying a line and its deck costs as much as they are long and wide, so neither may be larger
  /// than the site.
  private static void requireWithin(Box site, Element host) {
    List<Position> corners = corners(host);
    for (int i = 0; i < corners.size(); i++) {
      Position at = corners.get(i);
      if (!contains(site, at)) {
        throw refusal(host, "has corner " + (i + 1) + " of its line outside the site");
      }
    }

    long width = width(host);
    long span = Math.max(site.max().x() - site.min().x(), site.max().z() - site.min().z()) + 1;
    if (width > span) {
      throw refusal(host, "is " + width + " blocks wide, which is wider than the site");
    }
  }

  private static boolean contains(Box box, Position at) {
    return at.x() >= box.min().x()
        && at.x() <= box.max().x()
        && at.y() >= box.min().y()
        && at.y() <= box.max().y()
        && at.z() >= box.min().z()
        && at.z() <= box.max().z();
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
    if (corners.size() > MAX_CORNERS) {
      throw refusal(host, "has a line of " + corners.size() + " corners, more than " + MAX_CORNERS);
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

      int end = i == corners.size() - 1 ? walk.size() - 1 : station(host, corners, radii, walk, i);
      if (end <= start) {
        throw folded(host, i);
      }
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

  /// The station of a corner the line passes through: the last cell of the line made of the corners
  /// up to it.
  ///
  /// That walk is not always the start of the whole line's. A walk undoes a step that goes straight
  /// back, so where a line folds back on itself, laying the next leg takes cells out from before
  /// the corner. Such a line is refused.
  private static int station(
      Element host, List<Position> corners, List<Long> radii, List<Path.Cell> walk, int corner) {
    var rounded = new ArrayList<>(radii.subList(0, corner));
    rounded.add(0L);

    List<Path.Cell> prefix;
    try {
      prefix = new Line(corners.subList(0, corner + 1), rounded).stations();
    } catch (IllegalArgumentException unfit) {
      throw folded(host, corner);
    }

    if (prefix.size() > walk.size()) {
      throw folded(host, corner);
    }
    for (int i = 0; i < prefix.size(); i++) {
      if (!prefix.get(i).at().equals(walk.get(i).at())) {
        throw folded(host, corner);
      }
    }
    return prefix.size() - 1;
  }

  private static Refusal folded(Element host, int corner) {
    return refusal(host, "has a line that folds back on itself at corner " + (corner + 1));
  }

  private static Refusal unlayable(Element host, IllegalArgumentException unfit) {
    return refusal(host, "has a line that cannot be laid: " + unfit.getMessage());
  }

  /// The height `step` stations into a run of `run` stations, rounded to a whole block with halves
  /// going up. The sum is taken in big integers, so no height a site can hold overflows it.
  private static long height(long from, long to, long step, long run) {
    if (run == 0) {
      return to;
    }

    BigInteger rise = BigInteger.valueOf(to).subtract(BigInteger.valueOf(from));
    BigInteger twice = BigInteger.valueOf(run).shiftLeft(1);
    BigInteger sum = rise.multiply(BigInteger.valueOf(step).shiftLeft(1)).add(twice.shiftRight(1));
    // `mod` is never negative, so this divides toward the block below.
    BigInteger climbed = sum.subtract(sum.mod(twice)).divide(twice);
    return BigInteger.valueOf(from).add(climbed).longValueExact();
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

  /// The station nearest to a column in plan, the earlier one when two are as near. It looks at the
  /// square rings around the column, nearest first, until no farther ring can hold a station as
  /// near.
  static int nearest(Position column, Map<Position, Integer> firstStations) {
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
