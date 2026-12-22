package fixture.road;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;

/// The height rule of the stand-in road. The solver and the lowerer both work from this class, so
/// the formation and the deck agree.
///
/// The road's ends and the corners its line passes through lie on stations, and the height changes
/// evenly by station between them. An arc and the legs beside it are level, so a rounded corner
/// needs no station of its own. This class is in the Engine part, so it keeps to the bytecode
/// allow-list and reports no reasons: the solver checks a design before asking for heights.
public final class Profile {
  /// The widest deck a road takes. The lowerer cannot see the site, so the road has limits of its
  /// own on what it will lay.
  public static final long MAX_WIDTH = 65;

  /// The longest line a road takes, in blocks along x and z added over its legs.
  public static final long MAX_LENGTH = 65_536;

  /// The most corners a road takes. Each one the line passes through costs a walk of the line up to
  /// it.
  public static final long MAX_CORNERS = 1024;

  /// What [#cornerStations] gives a corner at which the line folds back on itself.
  public static final int FOLDED = -2;

  /// The largest radius a walked path takes.
  public static final long MAX_RADIUS = 33_554_432;

  /// A surface with an edge on each side.
  public static final long LEAST_WIDTH = 3;

  /// The farthest a corner may lie from 0 along any axis, so that no height overflows.
  private static final long MAX_COORDINATE = 33_554_432;

  private Profile() {}

  /// Whether the members are ones a deck can be laid from: an odd width, one radius for each inner
  /// corner where radii are written, and corners that a line can run through. The path itself can
  /// still refuse the line.
  public static boolean takes(
      List<Position> corners, boolean radiiWritten, List<Long> inner, long width) {
    if (width < LEAST_WIDTH || width > MAX_WIDTH || width % 2 == 0) {
      return false;
    }
    if (radiiWritten && inner.size() != corners.size() - 2) {
      return false;
    }
    for (long radius : inner) {
      if (radius < 0 || radius > MAX_RADIUS) {
        return false;
      }
    }
    return takesCorners(corners);
  }

  /// Whether there are two corners or more but not too many, each within reach and in another
  /// column than the one before, on a line that is not too long.
  private static boolean takesCorners(List<Position> corners) {
    if (corners.size() < 2 || corners.size() > MAX_CORNERS) {
      return false;
    }

    for (int i = 0; i < corners.size(); i++) {
      Position corner = corners.get(i);
      if (beyondReach(corner.x()) || beyondReach(corner.y()) || beyondReach(corner.z())) {
        return false;
      }
      if (i > 0 && corner.x() == corners.get(i - 1).x() && corner.z() == corners.get(i - 1).z()) {
        return false;
      }
    }
    return length(corners) <= MAX_LENGTH;
  }

  private static boolean beyondReach(long coordinate) {
    return coordinate < -MAX_COORDINATE || coordinate > MAX_COORDINATE;
  }

  /// The blocks along x and z added over the legs, for corners within reach.
  public static long length(List<Position> corners) {
    long length = 0;
    for (int i = 1; i < corners.size(); i++) {
      length += StrictMath.abs(corners.get(i).x() - corners.get(i - 1).x());
      length += StrictMath.abs(corners.get(i).z() - corners.get(i - 1).z());
    }
    return length;
  }

  /// The corners moved to one height, as a walked path takes them.
  public static List<Position> level(List<Position> corners, long y) {
    var level = new ArrayList<Position>();
    for (Position corner : corners) {
      level.add(new Position(corner.x(), y, corner.z()));
    }
    return level;
  }

  /// The radius at every corner: 0 at both ends and the written entries between them, or 0 at every
  /// corner when there are none.
  public static List<Long> radii(int corners, List<Long> inner) {
    var radii = new ArrayList<Long>();
    radii.add(0L);
    for (int i = 1; i < corners - 1; i++) {
      radii.add(inner.size() == 0 ? 0L : inner.get(i - 1));
    }
    radii.add(0L);
    return radii;
  }

  /// Which way the line turns at an inner corner: 0 when it goes straight on.
  public static long turn(List<Position> corners, int i) {
    Position before = corners.get(i - 1);
    Position at = corners.get(i);
    Position after = corners.get(i + 1);
    return (at.x() - before.x()) * (after.z() - at.z())
        - (at.z() - before.z()) * (after.x() - at.x());
  }

  /// Whether the line turns in an arc at a corner, which it then does not pass through.
  public static boolean curves(List<Position> corners, List<Long> radii, int i) {
    return i > 0 && i < corners.size() - 1 && radii.get(i) > 0 && turn(corners, i) != 0;
  }

  /// The station of each corner, -1 for a rounded one. A corner the line passes through is the end
  /// of the line made of the corners up to it, so its station is the last of that prefix's walk.
  ///
  /// The prefix's walk is not always the start of the whole line's. A walk undoes a step that goes
  /// straight back, so where a line folds back on itself, laying the next leg takes cells out from
  /// before the corner. Such a corner, and one whose station is not beyond the one before it, is
  /// [#FOLDED], and the corners after it are not looked at.
  public static int[] cornerStations(
      List<Position> corners, List<Long> radii, List<Path.Cell> walk) {
    var stations = new int[corners.size()];
    int last = 0;
    for (int i = 1; i < corners.size(); i++) {
      if (curves(corners, radii, i)) {
        stations[i] = -1;
        continue;
      }

      int station = i == corners.size() - 1 ? walk.size() - 1 : prefixEnd(corners, radii, walk, i);
      if (station <= last) {
        stations[i] = FOLDED;
        return stations;
      }
      stations[i] = station;
      last = station;
    }
    return stations;
  }

  /// The first corner that [#cornerStations] marked [#FOLDED], or -1.
  public static int folded(int[] cornerStations) {
    for (int i = 0; i < cornerStations.length; i++) {
      if (cornerStations[i] == FOLDED) {
        return i;
      }
    }
    return -1;
  }

  /// The last station of the walk of the line up to a corner, or [#FOLDED] when that walk is not
  /// the start of the whole line's, cell for cell in plan.
  private static int prefixEnd(
      List<Position> corners, List<Long> radii, List<Path.Cell> walk, int corner) {
    var plan = new ArrayList<Position>();
    var rounded = new ArrayList<Long>();
    for (int i = 0; i <= corner; i++) {
      plan.add(new Position(corners.get(i).x(), walk.get(0).at().y(), corners.get(i).z()));
      rounded.add(i == corner ? 0L : radii.get(i));
    }

    List<Path.Cell> prefix;
    try {
      prefix = new Path(plan, rounded, Path.Laying.WALKED).cells(0);
    } catch (IllegalArgumentException unfit) {
      return FOLDED;
    }
    if (prefix.size() > walk.size()) {
      return FOLDED;
    }
    for (int i = 0; i < prefix.size(); i++) {
      Position own = prefix.get(i).at();
      Position whole = walk.get(i).at();
      if (own.x() != whole.x() || own.z() != whole.z()) {
        return FOLDED;
      }
    }
    return prefix.size() - 1;
  }

  /// The height of every station. A rounded corner and its neighbors share one height, so the runs
  /// between the corners that have stations cover the whole road.
  public static long[] heights(List<Position> corners, int[] cornerStations, int count) {
    var heights = new long[count];
    int from = 0;
    for (int i = 1; i < corners.size(); i++) {
      if (cornerStations[i] < 0) {
        continue;
      }

      int start = cornerStations[from];
      int run = cornerStations[i] - start;
      for (int step = 0; step <= run; step++) {
        heights[start + step] = height(corners.get(from).y(), corners.get(i).y(), step, run);
      }
      from = i;
    }
    return heights;
  }

  /// The height `step` stations into a run of `run` stations, worked out in whole numbers and
  /// rounded once, with halves going up.
  public static long height(long from, long to, long step, long run) {
    if (run == 0) {
      return to;
    }
    return from + StrictMath.floorDiv(2 * (to - from) * step + run, 2 * run);
  }
}
