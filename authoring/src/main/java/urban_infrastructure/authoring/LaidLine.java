package urban_infrastructure.authoring;

import earthworks.authoring.Line;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;

/// Corners laid in plan, with a height for every station. A host's line and a structure's own line
/// are both laid here, so the same corners give the same stations and heights either way.
///
/// @param corners the written corners, with their heights
/// @param radii the radius at each corner, 0 at both ends
/// @param line the corners laid in plan
/// @param stations one cell for each station, in station order, at its surface height
/// @param runs the runs of the line, in station order
record LaidLine(
    List<Position> corners,
    List<Long> radii,
    Line line,
    List<Position> stations,
    List<LaidLine.Run> runs) {
  /// The most corners a line may have. Each one the line passes through costs a walk of the line up
  /// to it.
  static final int MAX_CORNERS = 1024;

  /// The most blocks a line may run from corner to corner, counted as [#length] does. A solved file
  /// holds no more.
  static final int MAX_LENGTH = Solved.MAX_STATIONS - 1;

  LaidLine {
    corners = List.copyOf(corners);
    radii = List.copyOf(radii);
    stations = List.copyOf(stations);
    runs = List.copyOf(runs);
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

  /// The line between two neighboring corners that lie on stations. Its height changes evenly.
  ///
  /// @param corner the index of the corner that ends the run
  /// @param start the station the run starts at
  /// @param end the station it ends at
  record Run(int corner, int start, int end) {}

  /// Corners that no line can be made of. The caller says so in its own terms.
  static final class Unlayable extends RuntimeException {
    private static final long serialVersionUID = 1L;

    enum Fault {
      /// The Engine cannot lay a walked path on the corners and radii.
      UNFIT,
      FOLDED,
      CURVED_CLIMB
    }

    private final Fault fault;
    private final int corner;

    private Unlayable(Fault fault, int corner, String message) {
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

  /// Lays the corners and gives every station its height. The ends and the corners the line passes
  /// through lie on stations, and the height changes evenly between them. An arc and the legs
  /// beside it are level, so a rounded corner needs no station of its own.
  ///
  /// @param corners at least two corners
  /// @param radii one radius for each corner
  /// @throws Unlayable when the line cannot be laid, folds back on itself, or rounds a corner that
  ///   climbs
  static LaidLine of(List<Position> corners, List<Long> radii) {
    Line line;
    List<Path.Cell> walk;
    try {
      line = new Line(corners, radii);
      walk = line.stations();
    } catch (IllegalArgumentException unfit) {
      throw new Unlayable(Unlayable.Fault.UNFIT, -1, unfit.getMessage());
    }

    var heights = new long[walk.size()];
    var runs = new ArrayList<Run>();
    Position from = corners.getFirst();
    int start = 0;

    for (int i = 1; i < corners.size(); i++) {
      Position corner = corners.get(i);
      if (i < corners.size() - 1 && curves(corners, radii, i)) {
        requireLevel(corners, i);
        continue;
      }

      int end = i == corners.size() - 1 ? walk.size() - 1 : station(corners, radii, walk, i);
      if (end <= start) {
        throw folded(i);
      }
      for (int station = start; station <= end; station++) {
        heights[station] = height(from.y(), corner.y(), station - start, end - start);
      }
      runs.add(new Run(i, start, end));
      from = corner;
      start = end;
    }

    var stations = new ArrayList<Position>(walk.size());
    for (int station = 0; station < walk.size(); station++) {
      Position at = walk.get(station).at();
      stations.add(new Position(at.x(), heights[station], at.z()));
    }
    return new LaidLine(corners, radii, line, stations, runs);
  }

  /// Whether the line turns in an arc at an inner corner.
  static boolean curves(List<Position> corners, List<Long> radii, int i) {
    Position before = corners.get(i - 1);
    Position at = corners.get(i);
    Position after = corners.get(i + 1);
    long cross =
        (at.x() - before.x()) * (after.z() - at.z()) - (at.z() - before.z()) * (after.x() - at.x());
    return radii.get(i) > 0 && cross != 0;
  }

  private static void requireLevel(List<Position> corners, int i) {
    long height = corners.get(i).y();
    if (corners.get(i - 1).y() != height || corners.get(i + 1).y() != height) {
      throw new Unlayable(Unlayable.Fault.CURVED_CLIMB, i, "a rounded corner climbs");
    }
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
