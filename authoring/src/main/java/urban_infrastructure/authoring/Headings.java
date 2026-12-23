package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The way a section of the kit is turned at each station of a line.
///
/// The Engine reads the heading of a cell of an arc off that cell alone and counts a leg at 45
/// degrees as east or west, so beside such a leg one cell of an arc can read north or south between
/// two that read east. An arc turns one way only, so a heading that one corner's arc leaves and
/// takes again was never left, and the stations between take it too. A corner is judged over its
/// arc and the legs beside it, as far as the middle of the straight part of each, so two corners
/// that follow each other are judged apart.
final class Headings {
  private Headings() {}

  /// A point of the line in plan.
  private record Point(double x, double z) {}

  /// The heading of each station of the whole line, so that a structure that starts partway has the
  /// same ones.
  ///
  /// @param walk the cells that the Engine gives the stations of the line
  static List<Side> of(LaidLine line, List<Path.Cell> walk) {
    var headings = new ArrayList<>(walk.stream().map(Path.Cell::facing).toList());
    int corner = 0;
    for (LaidLine.Run run : line.runs()) {
      // A run ends at every corner that does not turn in an arc, so those inside it all do.
      int from = run.start();
      for (int i = corner + 1; i < run.corner(); i++) {
        int start = station(walk, middle(line, i - 1), from);
        from = station(walk, middle(line, i), start);
        keep(headings.subList(start, from + 1));
      }
      corner = run.corner();
    }
    return headings;
  }

  /// Gives each station between two of one heading that heading.
  private static void keep(List<Side> headings) {
    for (int i = 0; i < headings.size(); i++) {
      int last = headings.lastIndexOf(headings.get(i));
      Collections.fill(headings.subList(i, last + 1), headings.get(i));
      i = last;
    }
  }

  /// The middle of the straight part of a leg, which starts at the corner of its index.
  private static Point middle(LaidLine line, int leg) {
    Position from = line.corners().get(leg);
    Position to = line.corners().get(leg + 1);
    double dx = to.x() - from.x();
    double dz = to.z() - from.z();
    double length = StrictMath.sqrt(dx * dx + dz * dz);
    double along = (tangent(line, leg) + length - tangent(line, leg + 1)) / 2;
    return new Point(from.x() + along * dx / length, from.z() + along * dz / length);
  }

  /// How far the arc at a corner reaches along each of its legs, 0 where there is none. This is the
  /// Engine's own sum.
  private static double tangent(LaidLine line, int corner) {
    List<Position> corners = line.corners();
    if (corner == 0
        || corner == corners.size() - 1
        || !LaidLine.curves(corners, line.radii(), corner)) {
      return 0;
    }
    Position before = corners.get(corner - 1);
    Position at = corners.get(corner);
    Position after = corners.get(corner + 1);
    double ax = at.x() - before.x();
    double az = at.z() - before.z();
    double bx = after.x() - at.x();
    double bz = after.z() - at.z();
    double lengths = StrictMath.sqrt(ax * ax + az * az) * StrictMath.sqrt(bx * bx + bz * bz);
    return line.radii().get(corner) * Math.abs(ax * bz - az * bx) / (lengths + ax * bx + az * bz);
  }

  /// The station nearest to a point where the line first comes to it at or after a station, so that
  /// a line that crosses itself is read at the right pass.
  private static int station(List<Path.Cell> walk, Point point, int from) {
    int last = walk.size() - 1;
    int station = from;
    while (station < last && squared(walk.get(station), point) > 1) {
      station++;
    }
    while (station < last
        && squared(walk.get(station + 1), point) <= squared(walk.get(station), point)) {
      station++;
    }
    return station;
  }

  private static double squared(Path.Cell cell, Point point) {
    double x = cell.at().x() - point.x();
    double z = cell.at().z() - point.z();
    return x * x + z * z;
  }
}
