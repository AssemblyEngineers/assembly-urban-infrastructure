package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Solved;
import urban_infrastructure.SteppedHeights;

/// Corners laid in plan, with a height for every station. A host's line and a structure's own line
/// are both laid here, so the same corners give the same stations and heights either way.
///
/// @param corners the written corners, with their heights
/// @param radii the radius at each corner, 0 at both ends
/// @param line the corners laid in plan
/// @param stations one cell for each station, in station order, at its surface height
/// @param runs the runs between the corners that the line passes through, in station order
/// @param legs the run from each corner to the next, the station of a rounded corner being the one
///   that [SteppedHeights#cornerStation] gives it
record LaidLine(
    List<Position> corners,
    List<Long> radii,
    Line line,
    List<Position> stations,
    List<LaidLine.Run> runs,
    List<LaidLine.Run> legs) {
  /// The most corners a line may have. Each one costs a walk of the line up to it or to the corner
  /// after it.
  static final int MAX_CORNERS = 1024;

  /// The most by which two columns of a deck that share a side may differ.
  static final long STEP = 1;

  /// The most blocks a line may run from corner to corner, counted as [#length] does. A solved file
  /// holds no more.
  static final int MAX_LENGTH = Solved.MAX_STATIONS - 1;

  LaidLine {
    corners = List.copyOf(corners);
    radii = List.copyOf(radii);
    stations = List.copyOf(stations);
    runs = List.copyOf(runs);
    legs = List.copyOf(legs);
  }

  /// The blocks from corner to corner, each leg measured along x and along z, which is how a solved
  /// file bounds a line. A walked line steps one face at a time, so it has about a station for
  /// each. Counting needs no walk, so a line too long is refused before any of it is laid. The
  /// corners have to be inside a site, so that no difference overflows.
  static long length(List<Position> corners) {
    long length = 0;
    for (int i = 1; i < corners.size(); i++) {
      Position from = corners.get(i - 1);
      Position to = corners.get(i);
      length += Math.abs(to.x() - from.x()) + Math.abs(to.z() - from.z());
    }
    return length;
  }

  /// The fewest stations that [#of] can give these corners. A walked line has at least a station
  /// for each block along x and along z between two corners that it passes through, and it cuts
  /// inside a rounded one.
  static long fewestStations(List<Position> corners, List<Long> radii) {
    var passed = new ArrayList<Position>();
    for (int i = 0; i < corners.size(); i++) {
      if (i == 0 || i == corners.size() - 1 || !curves(corners, radii, i)) {
        passed.add(corners.get(i));
      }
    }
    return length(passed) + 1;
  }

  /// The line between two corners, of those that the line passes through for [#runs] and of all of
  /// them for [#legs]. A leg's height changes evenly.
  ///
  /// @param corner the index of the corner that ends the run
  /// @param start the station the run starts at
  /// @param end the station it ends at
  record Run(int corner, int start, int end) {}

  /// A drawn leg and the part of it that the stretch uses.
  record Steep(Run run, int enters, int leaves, BigInteger climbed, BigInteger length) {}

  /// Judge the whole drawn leg wherever the stretch uses at least one step of it.
  Optional<Steep> tooSteep(int first, int last, Rational limit) {
    for (Run run : legs) {
      int enters = Math.max(run.start(), first);
      int leaves = Math.min(run.end(), last);
      if (enters >= leaves) {
        continue;
      }

      // The grade is that of the leg as drawn, wherever its steps are placed.
      BigInteger climbed =
          BigInteger.valueOf(corners.get(run.corner()).y())
              .subtract(BigInteger.valueOf(corners.get(run.corner() - 1).y()));
      BigInteger rise = climbed.abs();
      BigInteger length = BigInteger.valueOf(run.end() - run.start());
      // Cross-multiplied, so the comparison is exact.
      BigInteger steepness = rise.multiply(BigInteger.valueOf(limit.denominator()));
      BigInteger allowed = length.multiply(BigInteger.valueOf(limit.numerator()));
      if (rise.signum() == 0 || steepness.compareTo(allowed) <= 0) {
        continue;
      }

      return Optional.of(new Steep(run, enters, leaves, climbed, length));
    }
    return Optional.empty();
  }

  /// Corners that no line can be made of. The caller says so in its own terms.
  static final class Unlayable extends RuntimeException {
    private static final long serialVersionUID = 1L;

    enum Fault {
      /// The Engine cannot lay a walked path on the corners and radii.
      UNFIT,
      FOLDED,
      /// Two corners have one station and two heights.
      CROWDED
    }

    private final Fault fault;
    private final int corner;

    private Unlayable(Fault fault, int corner, @Nullable String message) {
      super(message);
      this.fault = fault;
      this.corner = corner;
    }

    Fault fault() {
      return fault;
    }

    /// The index of the corner at fault. An unfit line has none, and gives -1.
    int corner() {
      return corner;
    }
  }

  /// Lays the corners and gives every station its height on the grade as drawn. The ends and the
  /// corners the line passes through lie on stations, a rounded corner has the station nearest to
  /// it, and the height changes evenly from each corner to the next. [#stepped] places the steps
  /// where that grade would step a deck too far.
  ///
  /// @param corners at least two corners
  /// @param radii one radius for each corner
  /// @throws Unlayable when the line cannot be laid or folds back on itself
  static LaidLine of(List<Position> corners, List<Long> radii) {
    Line line;
    List<Path.Cell> walk;
    try {
      line = new Line(corners, radii);
      walk = line.stations();
    } catch (IllegalArgumentException unfit) {
      throw new Unlayable(Unlayable.Fault.UNFIT, -1, unfit.getMessage());
    }

    List<Position> cells = walk.stream().map(Path.Cell::at).toList();
    var runs = new ArrayList<Run>();
    var legs = new ArrayList<Run>();
    int start = 0;
    int reached = 0;
    int laid = 0;

    for (int i = 1; i < corners.size(); i++) {
      if (i < corners.size() - 1 && curves(corners, radii, i)) {
        continue;
      }

      int end = i == corners.size() - 1 ? walk.size() - 1 : station(corners, radii, walk, i);
      if (end <= start) {
        throw folded(i);
      }
      // The corners since the last one the line passes through are rounded.
      for (int rounded = laid + 1; rounded < i; rounded++) {
        int at = SteppedHeights.cornerStation(cells, corners, radii, rounded, reached);
        legs.add(leg(corners, rounded, reached, at));
        reached = at;
      }
      legs.add(leg(corners, i, reached, end));
      runs.add(new Run(i, start, end));
      start = end;
      reached = end;
      laid = i;
    }

    var stations = new ArrayList<Position>(cells);
    for (Run leg : legs) {
      long from = corners.get(leg.corner() - 1).y();
      long to = corners.get(leg.corner()).y();
      for (int station = leg.start(); station <= leg.end(); station++) {
        Position at = cells.get(station);
        long y = height(from, to, station - leg.start(), leg.end() - leg.start());
        stations.set(station, new Position(at.x(), y, at.z()));
      }
    }
    return new LaidLine(corners, radii, line, stations, runs, legs);
  }

  private static Run leg(List<Position> corners, int corner, int start, int end) {
    if (start == end && corners.get(corner).y() != corners.get(corner - 1).y()) {
      throw new Unlayable(Unlayable.Fault.CROWDED, corner, "two corners have one station");
    }
    return new Run(corner, start, end);
  }

  /// Whether every corner has one height, so that no station climbs.
  boolean level() {
    long height = corners.getFirst().y();
    return corners.stream().allMatch(corner -> corner.y() == height);
  }

  /// This line with the heights of its stations placed so that some decks climb in steps of at most
  /// `most` blocks, as [SteppedHeights] places them. The line is given back as it is when it is
  /// level, when the grade as drawn keeps the step, and when no heights keep it.
  LaidLine stepped(List<SteppedHeights.Deck> decks, long most) {
    if (level()) {
      return this;
    }

    var at = new int[corners.size()];
    for (Run leg : legs) {
      at[leg.corner()] = leg.end();
    }

    long[] heights = SteppedHeights.place(stations, corners, at, decks, most);
    if (heights == null) {
      return this;
    }
    var placed = new ArrayList<Position>(stations.size());
    for (int station = 0; station < stations.size(); station++) {
      Position cell = stations.get(station);
      placed.add(new Position(cell.x(), heights[station], cell.z()));
    }
    return at(placed);
  }

  /// This line with other heights at its stations, such as those that [#stepped] placed.
  LaidLine at(List<Position> placed) {
    return new LaidLine(corners, radii, line, placed, runs, legs);
  }

  /// Whether the line turns in an arc at an inner corner.
  static boolean curves(List<Position> corners, List<Long> radii, int i) {
    return radii.get(i) > 0 && turns(corners, i);
  }

  /// Whether the legs at an inner corner change direction in plan, with or without an arc.
  static boolean turns(List<Position> corners, int i) {
    Position before = corners.get(i - 1);
    Position at = corners.get(i);
    Position after = corners.get(i + 1);
    long cross =
        (at.x() - before.x()) * (after.z() - at.z()) - (at.z() - before.z()) * (after.x() - at.x());
    return cross != 0;
  }

  /// The station of a corner the line passes through: the last cell of the line made of the corners
  /// up to it.
  ///
  /// That walk is not always the start of the whole line's. A walk undoes a step that goes straight
  /// back, so where a line folds back on itself, laying the next leg takes cells out from before
  /// the corner. Such a line is refused.
  private static int station(
      List<Position> corners, List<Long> radii, List<Path.Cell> walk, int corner) {
    var rounded = new ArrayList<>(radii.subList(0, corner));
    rounded.add(0L);

    List<Path.Cell> prefix;
    try {
      prefix = new Line(corners.subList(0, corner + 1), rounded).stations();
    } catch (IllegalArgumentException unfit) {
      throw folded(corner);
    }

    if (prefix.size() > walk.size()) {
      throw folded(corner);
    }
    for (int i = 0; i < prefix.size(); i++) {
      if (!prefix.get(i).at().equals(walk.get(i).at())) {
        throw folded(corner);
      }
    }
    return prefix.size() - 1;
  }

  private static Unlayable folded(int corner) {
    return new Unlayable(Unlayable.Fault.FOLDED, corner, "the line folds back on itself");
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
}
