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
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// The line a host element keeps, as a structure that carries or crosses it reads it. The README's
/// "API for other extensions" states the rules this follows.
///
/// @param laid the host's corners laid in plan, with a height for every station
/// @param roadway one cell for each column under the deck, at the height of the station nearest to
///   it, in order of x and then z. Where the line passes over itself a column still has one height,
///   so this does not say where the other deck is
record HostLine(LaidLine laid, List<Position> roadway) {
  private static final Name LINE = new Name("line");
  private static final Name RADIUS = new Name("radius");
  private static final Name WIDTH = new Name("width");

  HostLine {
    roadway = List.copyOf(roadway);
  }

  /// The written corners, with their heights.
  List<Position> corners() {
    return laid.corners();
  }

  /// The radius at every corner, 0 at both ends.
  List<Long> radii() {
    return laid.radii();
  }

  /// The corners laid in plan.
  Line line() {
    return laid.line();
  }

  /// One cell for each station, in station order, at its surface height.
  List<Position> stations() {
    return laid.stations();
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

    long length = LaidLine.length(corners);
    if (length > LaidLine.MAX_LENGTH) {
      throw refusal(
          host,
          "has a line "
              + length
              + " blocks long, measured along x and z, more than "
              + LaidLine.MAX_LENGTH);
    }

    // The corners are checked first, since a line that folds back on itself says more than a deck
    // that cannot be laid along it.
    LaidLine laid = lay(host, corners, radii);

    List<Path.BandCell> band;
    try {
      band = laid.line().cells(width);
    } catch (IllegalArgumentException unfit) {
      throw refusal(
          host, "has a deck " + width + " wide that its line cannot carry: " + unfit.getMessage());
    }
    return new HostLine(laid, roadway(band, laid.stations()));
  }

  private static LaidLine lay(Element host, List<Position> corners, List<Long> radii) {
    try {
      return LaidLine.of(corners, radii);
    } catch (LaidLine.Unlayable unlayable) {
      int corner = unlayable.corner() + 1;
      String problem =
          switch (unlayable.fault()) {
            case UNFIT -> "has a line that cannot be laid: " + unlayable.getMessage();
            case FOLDED -> "has a line that folds back on itself at corner " + corner;
            case CURVED_CLIMB -> "both curves and climbs at corner " + corner + " of its line";
          };
      throw refusal(host, problem);
    }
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

  static boolean contains(Box box, Position at) {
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
    if (corners.size() > LaidLine.MAX_CORNERS) {
      throw refusal(
          host, "has a line of " + corners.size() + " corners, more than " + LaidLine.MAX_CORNERS);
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

  /// Gives each column of the deck the height of the station nearest to it in plan, the earlier one
  /// when two are as near.
  private static List<Position> roadway(List<Path.BandCell> band, List<Position> stations) {
    Map<Position, Integer> firstStations = firstStations(stations, 0, stations.size() - 1);

    return band.stream()
        .map(Path.BandCell::at)
        .sorted(Comparator.comparingLong(Position::x).thenComparingLong(Position::z))
        .map(column -> onSurface(column, stations.get(nearest(column, firstStations))))
        .toList();
  }

  /// The first station in each column that a run of the stations passes, by the column at y 0.
  static Map<Position, Integer> firstStations(List<Position> stations, int from, int to) {
    var firstStations = new HashMap<Position, Integer>();
    for (int station = from; station <= to; station++) {
      Position at = stations.get(station);
      firstStations.putIfAbsent(new Position(at.x(), 0, at.z()), station);
    }
    return firstStations;
  }

  private static Position onSurface(Position column, Position station) {
    return new Position(column.x(), station.y(), column.z());
  }

  /// The station nearest to a column in plan, the earlier one when two are as near.
  static int nearest(Position column, Map<Position, Integer> firstStations) {
    return nearest(column, firstStations, Integer.MAX_VALUE);
  }

  /// The station nearest to a column in plan among those at most `limit` cells from it along x and
  /// along z, the earlier one when two are as near, or -1 when there is none. It looks at the
  /// square rings around the column, nearest first, until no farther ring can hold a station as
  /// near.
  static int nearest(Position column, Map<Position, Integer> firstStations, long limit) {
    long best = Long.MAX_VALUE;
    int nearest = -1;
    for (long ring = 0; ring <= limit && ring * ring <= best; ring++) {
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
