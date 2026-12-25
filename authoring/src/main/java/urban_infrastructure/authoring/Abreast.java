package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// Which station of a structure each column of blocks belongs to, measured along its line, so that
/// a stretch of stations has ends square to the line.
///
/// A column that a station's own cell stands in belongs to that station, the earliest of several.
/// Any other lies abreast of one point of the line, the foot of the perpendicular from it to the
/// nearest part, the earlier of two as near, and belongs to the station nearest to that point along
/// the line, the earlier of two as near. So a column inside a tight bend goes with the part of the
/// line it is nearest to, and one outside a sharp corner with the corner.
final class Abreast {
  /// How much nearer a thing has to be to count as nearer, well above what rounding leaves.
  private static final double CLEARLY = 1e-6;

  /// The longest chord that stands for a part of a curve.
  private static final double CHORD = 0.5;

  /// The line as points that straight parts join, and how far along the line each is.
  private final List<double[]> points = new ArrayList<>();

  private final Map<Position, Integer> own;

  /// The stations of the structure by how far along the line they are.
  private final NavigableMap<Double, Integer> along = new TreeMap<>();

  /// @param corners the corners of the line
  /// @param radii the radius at each corner, 0 at both ends
  /// @param stations the stations of the whole line
  /// @param first the structure's first station
  /// @param last the structure's last station
  Abreast(List<Position> corners, List<Long> radii, List<Position> stations, int first, int last) {
    add(corners.getFirst().x(), corners.getFirst().z());
    for (int corner = 1; corner < corners.size() - 1; corner++) {
      bend(
          corners.get(corner - 1), corners.get(corner), corners.get(corner + 1), radii.get(corner));
    }
    add(corners.getLast().x(), corners.getLast().z());
    own = HostLine.firstStations(stations, first, last);
    for (int station = first; station <= last; station++) {
      Position at = stations.get(station);
      along.putIfAbsent(foot(at.x(), at.z()), station);
    }
  }

  /// The station that the column of a block belongs to.
  int station(Position block) {
    Integer standing = own.get(new Position(block.x(), 0, block.z()));
    if (standing != null) {
      return standing;
    }
    double foot = foot(block.x(), block.z());
    Map.Entry<Double, Integer> before = along.floorEntry(foot);
    Map.Entry<Double, Integer> after = along.ceilingEntry(foot);
    if (before == null) {
      return after.getValue();
    }
    boolean later = after != null && after.getKey() - foot < foot - before.getKey() - CLEARLY;
    return later ? after.getValue() : before.getValue();
  }

  /// How far along the line the foot of the perpendicular from a point is.
  private double foot(double x, double z) {
    double best = Double.MAX_VALUE;
    double foot = 0;
    for (int i = 1; i < points.size(); i++) {
      double[] from = points.get(i - 1);
      double[] to = points.get(i);
      double dx = to[0] - from[0];
      double dz = to[1] - from[1];
      double length = dx * dx + dz * dz;
      double share =
          length == 0 ? 0 : Math.clamp(((x - from[0]) * dx + (z - from[1]) * dz) / length, 0, 1);
      double offX = x - from[0] - share * dx;
      double offZ = z - from[1] - share * dz;
      double off = offX * offX + offZ * offZ;
      if (off < best - CLEARLY) {
        best = off;
        foot = from[2] + share * (to[2] - from[2]);
      }
    }
    return foot;
  }

  private void add(double x, double z) {
    double far = 0;
    if (!points.isEmpty()) {
      double[] last = points.getLast();
      far = last[2] + StrictMath.hypot(x - last[0], z - last[1]);
    }
    points.add(new double[] {x, z, far});
  }

  /// Adds the points of a corner: the corner itself where it is sharp, else the arc of its radius
  /// that leaves the leg before and joins the leg after.
  private void bend(Position before, Position corner, Position after, long radius) {
    double inX = corner.x() - before.x();
    double inZ = corner.z() - before.z();
    double outX = after.x() - corner.x();
    double outZ = after.z() - corner.z();
    double cross = inX * outZ - inZ * outX;
    double turn = StrictMath.atan2(Math.abs(cross), inX * outX + inZ * outZ);
    if (radius == 0 || turn == 0) {
      add(corner.x(), corner.z());
      return;
    }

    double length = StrictMath.hypot(inX, inZ);
    double cut = radius * StrictMath.tan(turn / 2);
    double side = Math.signum(cross);
    double startX = corner.x() - cut * inX / length;
    double startZ = corner.z() - cut * inZ / length;
    double centerX = startX - side * radius * inZ / length;
    double centerZ = startZ + side * radius * inX / length;
    double from = StrictMath.atan2(startZ - centerZ, startX - centerX);
    int chords = (int) Math.ceil(radius * turn / CHORD);
    for (int i = 0; i <= chords; i++) {
      double angle = from + side * turn * i / chords;
      add(centerX + radius * StrictMath.cos(angle), centerZ + radius * StrictMath.sin(angle));
    }
  }
}
