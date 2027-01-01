package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Line;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SteppedHeights;

/// The line a host element keeps, as a structure that carries or crosses it reads it. The
/// reference's "API for other extensions" states the rules this follows.
///
/// @param laid the host's corners laid in plan, with a height for every station
/// @param roadway the cells of the deck's surface in order of x, then z, then y. A column under one
///   pass of the line has one cell, at the height of the station nearest to it. A column under
///   several, where the line passes over itself, has a cell at the height of each
record HostLine(LaidLine laid, List<Position> roadway) {
  static final Name LINE = new Name("line");
  private static final Name RADIUS = new Name("radius");
  static final Name WIDTH = new Name("width");

  /// The farthest a corner of a line read without a site may lie from 0, the bound of the world
  /// that a tool's range line has too.
  private static final Box WORLD =
      new Box(
          new Position(-30_000_000, -30_000_000, -30_000_000),
          new Position(30_000_000, 30_000_000, 30_000_000));

  static final Comparator<Position> ROADWAY_ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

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

  /// Reads the host that the solve's target names, refusing one that reaches outside the assembly
  /// before any of it is laid.
  ///
  /// The target's kind declares a digest read of the member that names the host, which orders the
  /// host's solve first. It does not make the target's saved solution stale: its solver saves the
  /// host's digest, and its lowerer compares it.
  ///
  /// @throws Refusal when the named element cannot be read as a host of this site
  static HostLine read(Problem problem, Name host) {
    return read(problem.bounds(), problem.named(host));
  }

  /// As [#read(Problem, Name)], for an element that the caller already holds, such as the solve's
  /// own target.
  ///
  /// @param site the bounds of the site
  /// @throws Refusal when the element cannot be read as a host of this site
  static HostLine read(Box site, Element host) {
    requireWithin(site, host);
    return read(host);
  }

  /// @throws Refusal when the element cannot be read as a host
  static HostLine read(Element host) {
    List<Position> corners = corners(host, LINE);
    List<Long> radii = radii(host, corners.size());
    long width = width(host);
    requireLength(host, corners);

    // The corners are checked first, since a line that folds back on itself says more than a deck
    // that cannot be laid along it.
    LaidLine laid = lay(host, corners, radii);

    try {
      LaidLine stepped = stepped(laid, width);
      requireOnePass(host, stepped);
      return new HostLine(stepped, roadway(stepped, width));
    } catch (IllegalArgumentException unfit) {
      throw refusal(
          host, "has a deck " + width + " wide that its line cannot carry: " + unfit.getMessage());
    }
  }

  /// Lays the line that an element writes in `member`, without the width and the deck that
  /// [#read(Element)] asks for. A line that surely has more than `most` stations is not laid.
  ///
  /// @throws Refusal when the element writes no such line, or one that cannot be laid or that
  ///   reaches outside the world
  static Optional<LaidLine> path(Element host, Name member, long most) {
    List<Position> corners = corners(host, member);
    for (Position corner : corners) {
      if (!contains(WORLD, corner)) {
        throw refusal(host, "has a line that reaches outside the world");
      }
    }
    List<Long> radii = radii(host, corners.size());
    requireLength(host, corners);
    if (LaidLine.fewestStations(corners, radii) > most) return Optional.empty();
    return Optional.of(lay(host, corners, radii));
  }

  private static void requireLength(Element host, List<Position> corners) {
    long length = LaidLine.length(corners);
    if (length > LaidLine.MAX_LENGTH) {
      throw refusal(
          host,
          "has a line "
              + length
              + " blocks long, measured along x and z, more than "
              + LaidLine.MAX_LENGTH);
    }
  }

  /// The host's line with its steps where the host has to lay them: each column of its deck at the
  /// height of the station nearest to it. A level line is not asked for its deck here.
  ///
  /// @throws IllegalArgumentException when the line cannot carry the width
  private static LaidLine stepped(LaidLine laid, long width) {
    if (laid.level()) {
      return laid;
    }
    List<Path.BandCell> band = laid.line().cells(width);
    return laid.stepped(List.of(SteppedHeights.Deck.nearest(laid.stations(), band)), LaidLine.STEP);
  }

  /// Refuses a run that passes over itself at another height, as arcs in a row can. A column there
  /// would have the height of one pass only, since the deck of each run is laid as a whole.
  private static void requireOnePass(Element host, LaidLine laid) {
    for (LaidLine.Run run : laid.runs()) {
      var passed = firstStations(laid.stations(), run.start(), run.end());
      for (int station = run.start(); station <= run.end(); station++) {
        Position at = laid.stations().get(station);
        Position earlier =
            laid.stations().get(requireNonNull(passed.get(new Position(at.x(), 0, at.z()))));
        if (Math.abs(at.y() - earlier.y()) > LaidLine.STEP) {
          throw refusal(
              host, "has a line that passes over itself at [" + at.x() + ", " + at.z() + "]");
        }
      }
    }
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
            case CROWDED ->
                "has two corners of its line on one station, at two heights, at corner " + corner;
          };
      throw refusal(host, problem);
    }
  }

  /// Laying a line and its deck costs as much as they are long and wide, so neither may be larger
  /// than the site.
  private static void requireWithin(Box site, Element host) {
    List<Position> corners = corners(host, LINE);
    for (int i = 0; i < corners.size(); i++) {
      Position at = corners.get(i);
      if (!contains(site, at)) {
        throw refusal(host, "has corner " + (i + 1) + " of its line outside the assembly");
      }
    }

    long width = width(host);
    long span = Math.max(site.max().x() - site.min().x(), site.max().z() - site.min().z()) + 1;
    if (width > span) {
      throw refusal(host, "is " + width + " blocks wide, which is wider than the assembly");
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

  private static List<Position> corners(Element host, Name member) {
    List<Position> corners;
    try {
      corners = host.positions(member);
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
  /// when two are as near, and the height of every run of the line that passes over it. The band of
  /// each run is laid by itself, so a run that crosses over another does not take its column from
  /// it. A run that turns over itself has one height there, which [#requireOnePass] holds it to.
  ///
  /// A run's band ends square, so beside a sharp corner a column can be in the bands of both legs
  /// and have both their heights.
  ///
  /// @throws IllegalArgumentException when the line or one of its runs cannot carry the width
  private static List<Position> roadway(LaidLine laid, long width) {
    return roadwayOutside(laid, width, 0, -1);
  }

  /// The same roadway with the stations from first to last left out. The whole band and each
  /// separate pass have their own nearest station, so one may count where another does not.
  static List<Position> roadwayOutside(LaidLine laid, long width, int first, int last) {
    List<Position> stations = laid.stations();
    Set<Position> band = columns(laid.line(), width);
    var cells = new TreeSet<Position>(ROADWAY_ORDER);
    var whole = firstStations(stations, 0, stations.size() - 1);
    for (Position column : band) {
      int station = nearest(column, whole);
      if (station < first || station > last) {
        cells.add(onSurface(column, stations.get(station)));
      }
    }

    int from = 0;
    for (LaidLine.Run run : laid.runs()) {
      var passed = firstStations(stations, run.start(), run.end());
      for (Position column : columns(runLine(laid, from, run.corner()), width)) {
        if (band.contains(column)) {
          int station = nearest(column, passed);
          if (station < first || station > last) {
            cells.add(onSurface(column, stations.get(station)));
          }
        }
      }
      from = run.corner();
    }
    return List.copyOf(cells);
  }

  /// The cells of the runs that pass over or under one another: each column in the bands of two
  /// runs that are not neighbors, at the height of each. Two neighbors share a corner, where their
  /// square ends give a column heights that no deck has.
  ///
  /// The square ends of two runs that are not neighbors also meet where a line bends sharply twice
  /// within its width. A column there counts as passed twice, so a block can be given where the
  /// deck has none.
  static List<Position> crossings(LaidLine laid, long width) {
    List<Position> stations = laid.stations();
    Set<Position> band = columns(laid.line(), width);
    var passes = new LinkedHashMap<Position, List<int[]>>();
    int from = 0;
    int number = 0;
    for (LaidLine.Run run : laid.runs()) {
      var passed = firstStations(stations, run.start(), run.end());
      for (Position column : columns(runLine(laid, from, run.corner()), width)) {
        if (band.contains(column)) {
          passes
              .computeIfAbsent(column, _ -> new ArrayList<>())
              .add(new int[] {number, nearest(column, passed)});
        }
      }
      from = run.corner();
      number++;
    }

    var cells = new TreeSet<Position>(ROADWAY_ORDER);
    passes.forEach((column, over) -> {
      if (over.getLast()[0] - over.getFirst()[0] > 1) {
        over.forEach(pass -> cells.add(onSurface(column, stations.get(pass[1]))));
      }
    });
    return List.copyOf(cells);
  }

  /// The line of one run by itself: the corners from one that the line passes through to the next.
  private static Line runLine(LaidLine laid, int from, int to) {
    var radii = new ArrayList<>(laid.radii().subList(from, to + 1));
    radii.set(0, 0L);
    radii.set(radii.size() - 1, 0L);
    return new Line(laid.corners().subList(from, to + 1), radii);
  }

  private static Set<Position> columns(Line line, long width) {
    var columns = new LinkedHashSet<Position>();
    for (Path.BandCell cell : line.cells(width)) {
      columns.add(cell.at());
    }
    return columns;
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
