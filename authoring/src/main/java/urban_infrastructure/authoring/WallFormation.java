package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckMembers;

/// The ground a wall asks of an earthwork that fits it. Where the wall holds ground, each column
/// directly behind its top, and each beside a return on the side that is held, is held at the
/// height the ground there comes up to, with a face toward the wall, so that the earthwork slopes
/// away from the wall and may end in a step there. The columns that the wall or a support of it
/// stands in are held at the ground that is there, so that an earthwork neither digs that ground
/// from under them nor buries them deeper, and so are those that a top which follows the ground is
/// read from, so that the earthwork leaves the wall its height. Where the wall asks for a face, the
/// earthwork's slopes meet those columns, except where that could not be done: an earthwork that
/// must raise or lower the ground behind the wall carries its slopes around the ends and the
/// returns, so a column near such ground is held by itself, and the earthwork may end in a step
/// against it. A wall that asks for no face has each of them held by itself. The wall's own cells
/// are claimed by the solve, as every structure's are.
///
/// A wall that holds water and faces back has its water in front. The column in front of its top is
/// left to the earthwork, as is each step of its batter that the ground buries, and a footing past
/// its front is held at its own top where that is under the ground, so that a lake reaches the
/// face.
final class WallFormation {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private static final Formation.Side[] SIDES = {
    Formation.Side.WEST, Formation.Side.EAST, Formation.Side.NORTH, Formation.Side.SOUTH
  };

  private static final List<Position> NEIGHBORS =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  /// The gentlest slope, as blocks along for one up, that a face and a held column are expected to
  /// be joined by.
  private static final long GENTLEST = 3;

  /// A column behind the wall: the height it is held at, and the sides that the wall is on.
  private record Face(long top, EnumSet<Formation.Side> sides) {}

  private WallFormation() {}

  static void claim(
      WallDesign design, TypeLayout layout, Lowered lowered, StructureFormation formation) {
    var faces = new TreeMap<Position, Face>(ORDER);
    if (design.faces()) {
      faces(design, layout, lowered, faces);
    }
    faces.forEach((column, face) -> {
      for (Formation.Side side : face.sides()) {
        formation.face(
            Math.toIntExact(column.x()),
            Math.toIntExact(column.z()),
            Math.toIntExact(face.top()),
            side);
      }
    });
    hold(design, layout, lowered, faces, formation);
  }

  /// Adds the columns that the top follows the ground of: those beside the top, in front of it and
  /// behind, or behind alone where the top is read from there alone.
  private static void crest(WallDesign design, Set<Position> columns) {
    TypeSpec.Wall wall = design.type().spec().requiredWall();
    StructureLine line = design.line();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());
    for (int station = line.first(); station <= line.last(); station++) {
      boolean behind = design.terrain().crestBehind();
      for (long across : behind ? new long[] {-wall.thick()} : new long[] {1, -wall.thick()}) {
        for (Position at : walk.stretch(across, station)) {
          columns.add(new Position(at.x(), 0, at.z()));
        }
      }
    }
  }

  private static void faces(
      WallDesign design, TypeLayout layout, Lowered lowered, Map<Position, Face> faces) {
    TypeSpec.Wall wall = design.type().spec().requiredWall();
    long above = WallLayout.above(wall, design.request().choices());
    StructureLine line = design.line();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());

    // The wall's own columns: those under its top and those of its returns.
    Set<Position> columns = new HashSet<>(layout.wallReturns());
    for (int station = line.first(); station <= line.last(); station++) {
      for (long across = 1 - wall.thick(); across <= 0; across++) {
        for (Position at : walk.stretch(across, station)) {
          columns.add(new Position(at.x(), 0, at.z()));
        }
      }
    }
    List<Long> tops = layout.wallTops();
    long returns = design.request().choices().returns().orElse(wall.returns());
    for (int station = line.first(); station <= line.last(); station++) {
      long top = tops.get(station - line.first()) - above;
      // The ground behind the top, as far back as a return reaches.
      for (long across = -wall.thick() - returns; across <= -wall.thick(); across++) {
        for (Position at : walk.stretch(across, station)) {
          var column = new Position(at.x(), 0, at.z());
          if (!columns.contains(column)
              && !lowered.cells().containsKey(new Position(at.x(), top, at.z()))) {
            face(column, top, columns, faces);
          }
        }
      }
    }
  }

  /// Holds a column at a height with a face on each side that a column of the wall is on.
  private static void face(
      Position column, long top, Set<Position> columns, Map<Position, Face> faces) {
    var sides = EnumSet.noneOf(Formation.Side.class);
    for (int side = 0; side < SIDES.length; side++) {
      Position step = NEIGHBORS.get(side);
      if (columns.contains(new Position(column.x() + step.x(), 0, column.z() + step.z()))) {
        sides.add(SIDES[side]);
      }
    }
    if (!sides.isEmpty()) {
      faces.merge(
          column,
          new Face(top, sides),
          (one, other) -> {
            var both = EnumSet.copyOf(one.sides());
            both.addAll(other.sides());
            return new Face(Math.max(one.top(), other.top()), both);
          });
    }
  }

  /// Holds each column that the wall or a support stands in, or that its top is read from, and that
  /// has no face, at the highest natural ground that was there. A wall that asks for no face holds
  /// no ground, so each of its columns is held by itself, with a face on all four sides: slopes led
  /// away from them would move ground that is as it should be.
  private static void hold(
      WallDesign design,
      TypeLayout layout,
      Lowered lowered,
      Map<Position, Face> faces,
      StructureFormation formation) {
    var columns = new TreeSet<Position>(ORDER);
    columns.addAll(layout.wallColumns());
    // Held, a buried step of the batter would keep the ground over it between a lake and the face.
    if (design.holds() && design.faces()) {
      columns.removeAll(layout.wallSteps());
    }
    if (!design.followsLine()) {
      crest(design, columns);
    }
    for (CheckMembers.Support support : layout.members().supports()) {
      support.cells().forEach(at -> columns.add(new Position(at.x(), 0, at.z())));
      support.heads().forEach(at -> columns.add(new Position(at.x(), 0, at.z())));
    }
    columns.removeAll(faces.keySet());
    Set<Position> under =
        design.holds() && design.faces()
            ? Collections.unmodifiableSet(new TreeSet<>(layout.wallToes()))
            : Set.of();
    for (Position column : columns) {
      long ground = design.terrain().surface(column.x(), column.z());
      // Earthworks refuses ground that is held lower than the bed of a pool it is to dig.
      if (ground < design.problem().bounds().min().y()
          || design.terrain().toBeDug(column.x(), column.z())) {
        continue;
      }
      int x = Math.toIntExact(column.x());
      int z = Math.toIntExact(column.z());
      long top = under.contains(column) ? Math.min(ground, lowestRun(lowered, column)) : ground;
      if (!faces.isEmpty() && slopesMeet(column, top, faces)) {
        formation.column(x, z, Math.toIntExact(top), 0);
      } else {
        for (Formation.Side side : SIDES) {
          formation.face(x, z, Math.toIntExact(top), side);
        }
      }
    }
  }

  /// The top of the lowest run of blocks that the wall has in a column.
  private static long lowestRun(Lowered lowered, Position column) {
    var held = new TreeSet<Long>();
    lowered
        .cells()
        .keySet()
        .forEach(at -> {
          if (at.x() == column.x() && at.z() == column.z()) {
            held.add(at.y());
          }
        });
    long top = held.first();
    while (held.contains(top + 1)) {
      top++;
    }
    return top;
  }

  /// Whether slopes can lead from every face to a column held at `ground`.
  private static boolean slopesMeet(Position column, long ground, Map<Position, Face> faces) {
    for (Map.Entry<Position, Face> face : faces.entrySet()) {
      long along =
          Math.abs(face.getKey().x() - column.x()) + Math.abs(face.getKey().z() - column.z());
      if (Math.abs(face.getValue().top() - ground) * GENTLEST > along) {
        return false;
      }
    }
    return true;
  }
}
