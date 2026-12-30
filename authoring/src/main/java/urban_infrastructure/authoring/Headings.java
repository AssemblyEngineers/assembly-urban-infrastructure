package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The way a section of the kit is turned at each station of a line.
///
/// The Engine reads the heading of a cell of an arc off that cell alone and counts a leg at 45
/// degrees as east or west, so beside such a leg one cell of an arc can read north or south between
/// two that read east. An arc goes one way from the heading of the leg before it to that of the leg
/// after it, so here its stations take no heading that is not on that way.
///
/// Each corner that turns in an arc has the stations from the middle of the straight part of the
/// leg before it to the middle of that of the leg after it, or to where the line's run starts or
/// ends. The station in the middle of a leg between two arcs has the leg's heading, so the two
/// corners are judged apart, however short the straight part between them is.
final class Headings {
  /// The headings in the order that a turn to the right goes through them.
  private static final List<Side> RIGHTWARD = List.of(Side.EAST, Side.SOUTH, Side.WEST, Side.NORTH);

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
      // A run ends at every corner that does not turn in an arc, so those inside it all do. The
      // station where a run starts belongs to the leg before it.
      int from = run.start() == 0 ? 0 : run.start() + 1;
      for (int i = corner + 1; i < run.corner(); i++) {
        int to = i + 1 < run.corner() ? station(walk, middle(line, i), from, run.end()) : run.end();
        turn(headings.subList(from, to + 1), way(line, i));
        from = to;
      }
      corner = run.corner();
    }
    return headings;
  }

  /// Turns the stations of one corner, the last of them on the leg after it. A station with a
  /// heading that is not on the way takes that of the station after it.
  private static void turn(List<Side> stations, List<Side> way) {
    stations.set(stations.size() - 1, way.getLast());
    for (int station = stations.size() - 2; station >= 0; station--) {
      if (!way.contains(stations.get(station))) {
        stations.set(station, stations.get(station + 1));
      }
    }
  }

  /// The headings that the arc at a corner goes through, from that of the leg before it to that of
  /// the leg after it.
  private static List<Side> way(LaidLine line, int corner) {
    List<Position> corners = line.corners();
    Position before = corners.get(corner - 1);
    Position at = corners.get(corner);
    Position after = corners.get(corner + 1);
    long cross =
        (at.x() - before.x()) * (after.z() - at.z()) - (at.z() - before.z()) * (after.x() - at.x());
    int step = cross > 0 ? 1 : RIGHTWARD.size() - 1;

    var way = new ArrayList<>(List.of(heading(before, at)));
    Side last = heading(at, after);
    while (way.getLast() != last) {
      way.add(RIGHTWARD.get((RIGHTWARD.indexOf(way.getLast()) + step) % RIGHTWARD.size()));
    }
    return way;
  }

  /// The heading that the Engine gives a leg, read off a line of that leg alone.
  private static Side heading(Position from, Position to) {
    // A walked path lies at one height, and only the plan says which way a leg goes.
    var ends = List.of(new Position(from.x(), 0, from.z()), new Position(to.x(), 0, to.z()));
    var leg = new Path(ends, List.of(0L, 0L), Path.Laying.WALKED);
    return leg.cells(0).getFirst().facing();
  }

  /// The middle of the straight part of a leg, which starts at the corner of its index.
  private static Point middle(LaidLine line, int leg) {
    Position from = line.corners().get(leg);
    Position to = line.corners().get(leg + 1);
    double dx = to.x() - from.x();
    double dz = to.z() - from.z();
    double length = StrictMath.sqrt(dx * dx + dz * dz);
    List<Position> corners = line.corners();
    double along =
        (tangent(corners, line.radii(), leg) + length - tangent(corners, line.radii(), leg + 1))
            / 2;
    return new Point(from.x() + along * dx / length, from.z() + along * dz / length);
  }

  /// The way a line runs at a block of one of its arcs, square to the radius there, in thousandths
  /// along x and z, or nothing for a block that is on no arc.
  static Optional<Position> alongArc(List<Position> corners, List<Long> radii, Position at) {
    for (int i = 1; i + 1 < corners.size(); i++) {
      double reach = tangent(corners, radii, i);
      if (reach <= 0) {
        continue;
      }
      Position before = corners.get(i - 1);
      Position corner = corners.get(i);
      Position after = corners.get(i + 1);
      double inX = corner.x() - before.x();
      double inZ = corner.z() - before.z();
      double outX = after.x() - corner.x();
      double outZ = after.z() - corner.z();
      double in = StrictMath.sqrt(inX * inX + inZ * inZ);
      double out = StrictMath.sqrt(outX * outX + outZ * outZ);
      double startX = corner.x() - reach * inX / in;
      double startZ = corner.z() - reach * inZ / in;
      boolean begun = (at.x() - startX) * inX + (at.z() - startZ) * inZ > 0;
      boolean ended =
          (at.x() - corner.x() - reach * outX / out) * outX
                  + (at.z() - corner.z() - reach * outZ / out) * outZ
              >= 0;
      double side = Math.signum(inX * outZ - inZ * outX);
      double radius = radii.get(i);
      double fromX = at.x() - startX + side * radius * inZ / in;
      double fromZ = at.z() - startZ - side * radius * inX / in;
      double away = StrictMath.sqrt(fromX * fromX + fromZ * fromZ);
      // The cell of a station of this arc is within a block and a half of it.
      if (begun && !ended && Math.abs(away - radius) <= 1.5) {
        long x = Math.round(-side * fromZ / away * 1000);
        long z = Math.round(side * fromX / away * 1000);
        return Optional.of(new Position(x, 0, z));
      }
    }
    return Optional.empty();
  }

  /// How far the arc at a corner reaches along each of its legs, 0 where there is none. This is the
  /// Engine's own sum.
  private static double tangent(List<Position> corners, List<Long> radii, int corner) {
    if (corner == 0 || corner == corners.size() - 1 || !LaidLine.curves(corners, radii, corner)) {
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
    return radii.get(corner) * Math.abs(ax * bz - az * bx) / (lengths + ax * bx + az * bz);
  }

  /// The station nearest to a point where the line first comes to it between two stations, so that
  /// a line that crosses itself is read at the right pass.
  private static int station(List<Path.Cell> walk, Point point, int from, int to) {
    int station = from;
    while (station < to && squared(walk.get(station), point) > 1) {
      station++;
    }
    // A line that turns beside the point can step away from it and then come nearer.
    for (int next = station + 1; next <= to && squared(walk.get(next), point) <= 4; next++) {
      if (squared(walk.get(next), point) <= squared(walk.get(station), point)) {
        station = next;
      }
    }
    return station;
  }

  private static double squared(Path.Cell cell, Point point) {
    double x = cell.at().x() - point.x();
    double z = cell.at().z() - point.z();
    return x * x + z * z;
  }
}
