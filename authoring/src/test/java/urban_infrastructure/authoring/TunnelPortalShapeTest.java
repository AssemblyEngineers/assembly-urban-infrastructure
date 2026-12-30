package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The columns of the two shapes of a slanted mouth, for a portal that reaches four offsets to each
/// side of the line with an opening of two.
final class TunnelPortalShapeTest {
  private static final Position AT = new Position(100, 0, 200);
  private static final TunnelPortalShape.Offsets OPEN = new TunnelPortalShape.Offsets(-2, 2);

  /// Ways out of a mouth from 1 in 8 to 45 degrees, on both sides of x and of z.
  private static final List<Position> OUT =
      List.of(
          way(8, 1),
          way(-8, 1),
          way(8, -1),
          way(-8, -1),
          way(1, 8),
          way(-1, -8),
          way(20, 7),
          way(3, 1),
          way(1, -3),
          way(14, 5),
          way(-5, 14),
          way(5, 2),
          way(-2, 5),
          way(-5, -2),
          way(1, 1),
          way(-1, 1),
          way(-1, -1));

  private static Position way(long dx, long dz) {
    return new Position(dx, 0, dz);
  }

  private static TunnelPortalShape shape(Position out, int sign) {
    return new TunnelPortalShape(AT, out.x(), out.z(), sign);
  }

  @Test
  void aSlantOfThreeInEightIsTheSteepestWithASquareFace() {
    for (Position out :
        List.of(
            way(8, 3), way(-3, 8), way(800, -300), way(8, 1), way(3, 1), way(40, 15), way(14, 5))) {
      assertTrue(shape(out, 1).square(), out.toString());
    }
    for (Position out : List.of(way(799, 300), way(-300, 799), way(40, 16), way(5, 2), way(1, 1))) {
      assertTrue(shape(out, 1).slanted(), out.toString());
      assertFalse(shape(out, 1).square(), out.toString());
    }
    for (Position out : List.of(way(1, 0), way(0, -7))) {
      assertFalse(shape(out, 1).slanted(), out.toString());
      assertFalse(shape(out, 1).square(), out.toString());
    }
  }

  @Test
  void aSquareFaceIsFlatAcrossTheNearerAxisAndEvenToBothSides() {
    int checked = 0;
    for (Position out : OUT) {
      if (!shape(out, 1).square()) {
        continue;
      }
      checked++;
      boolean alongX = Math.abs(out.x()) > Math.abs(out.z());
      for (long ahead : new long[] {0, 3, 5}) {
        long front =
            alongX ? AT.x() + Long.signum(out.x()) * ahead : AT.z() + Long.signum(out.z()) * ahead;
        Map<Position, Boolean> face = shape(out, 1).squareFace(front, -4, 4, OPEN);

        assertTrue(
            face.keySet().stream().allMatch(at -> (alongX ? at.x() : at.z()) == front),
            out + " " + face.keySet());
        var rows = new TreeMap<Long, Boolean>();
        face.forEach((at, over) -> rows.put(alongX ? at.z() : at.x(), over));
        assertUnbroken(out, rows);
        assertWidths(out, shape(out, 1), face);
      }
    }
    assertEquals(11, checked);
  }

  @Test
  void anEvenFrameFollowsThePlaneSquareToTheLineAndIsTheSameOnBothSides() {
    int checked = 0;
    for (Position out : OUT) {
      if (shape(out, 1).square()) {
        continue;
      }
      checked++;
      boolean alongX = Math.abs(out.x()) >= Math.abs(out.z());
      Map<Position, Boolean> face = shape(out, 1).evenFrame(0, -4, 4, OPEN);

      var rows = new TreeMap<Long, Boolean>();
      face.forEach((at, over) -> {
        rows.put(alongX ? at.z() : at.x(), over);
        long along = (at.x() - AT.x()) * out.x() + (at.z() - AT.z()) * out.z();
        long major = Math.max(Math.abs(out.x()), Math.abs(out.z()));
        assertTrue(2 * Math.abs(along) <= major, out + " " + at);
        var mirrored = new Position(2 * AT.x() - at.x(), 0, 2 * AT.z() - at.z());
        assertEquals(over, face.get(mirrored), out + " " + at);
      });
      assertEquals(rows.size(), face.size(), out + " takes one column in each row");
      assertUnbroken(out, rows);
      assertWidths(out, shape(out, 1), face);
    }
    assertEquals(6, checked);
  }

  /// A line that is drawn the other way has its far mouth at its near end, the offsets to the sides
  /// changing places.
  @Test
  void theEndOfTheLineThatAMouthIsAtDoesNotChangeItsFace() {
    for (Position out : OUT) {
      var far = shape(out, 1);
      var near = shape(out, -1);
      Map<Position, Boolean> columns =
          far.square()
              ? far.squareFace(front(out), -5, 4, new TunnelPortalShape.Offsets(-3, 2))
              : far.evenFrame(0, -5, 4, new TunnelPortalShape.Offsets(-3, 2));
      Map<Position, Boolean> turned =
          near.square()
              ? near.squareFace(front(out), -4, 5, new TunnelPortalShape.Offsets(-2, 3))
              : near.evenFrame(0, -4, 5, new TunnelPortalShape.Offsets(-2, 3));

      assertFalse(columns.isEmpty());
      assertEquals(columns, turned, out.toString());
    }
  }

  private static long front(Position out) {
    return Math.abs(out.x()) >= Math.abs(out.z())
        ? AT.x() + 2 * Long.signum(out.x())
        : AT.z() + 2 * Long.signum(out.z());
  }

  /// The rows follow one another and those over the opening stand between the two jambs.
  private static void assertUnbroken(Position out, TreeMap<Long, Boolean> rows) {
    assertEquals(rows.size(), rows.lastKey() - rows.firstKey() + 1, out + " " + rows);
    String opening =
        rows.values().stream().map(over -> over ? "o" : "|").reduce("", String::concat);
    assertTrue(opening.matches("\\|+o+\\|+"), out + " " + opening);
  }

  /// Each side reaches the same distance from the line, to within the block that rounding takes.
  private static void assertWidths(
      Position out, TunnelPortalShape shape, Map<Position, Boolean> face) {
    double length = Math.hypot(out.x(), out.z());
    double least = 0;
    double most = 0;
    for (Position at : face.keySet()) {
      double across =
          shape.sign() * (out.x() * (at.z() - AT.z()) - out.z() * (at.x() - AT.x())) / length;
      least = Math.min(least, across);
      most = Math.max(most, across);
    }
    assertTrue(most <= 4.5 && -least <= 4.5, out + " " + least + " " + most);
    assertTrue(most > 3 && -least > 3, out + " " + least + " " + most);
  }
}
