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
  private Profile() {}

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

  /// The station of each corner, -1 for a rounded one. Null when the walk misses a corner that the
  /// line should pass through.
  public static int[] cornerStations(
      List<Position> corners, List<Long> radii, List<Path.Cell> walk) {
    var stations = new int[corners.size()];
    stations[corners.size() - 1] = walk.size() - 1;

    int from = 0;
    for (int i = 1; i < corners.size() - 1; i++) {
      if (curves(corners, radii, i)) {
        stations[i] = -1;
        continue;
      }

      from = stationOf(walk, corners.get(i), from);
      if (from < 0) {
        return null;
      }
      stations[i] = from;
    }
    return stations;
  }

  /// The first station at or after `from` in a corner's column, or -1.
  private static int stationOf(List<Path.Cell> walk, Position corner, int from) {
    for (int station = from; station < walk.size(); station++) {
      Position at = walk.get(station).at();
      if (at.x() == corner.x() && at.z() == corner.z()) {
        return station;
      }
    }
    return -1;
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
