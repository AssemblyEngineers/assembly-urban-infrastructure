package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Reads a road as a structure's solver does: through the solve's target, by the name it gives.
final class HostLineTest {
  private static final Name ROAD = new Name("road");

  /// A member the host's kind does not declare.
  private static final Object UNDECLARED = new Object();

  private static final Box SITE = new Box(new Position(-64, 0, -64), new Position(63, 127, 63));

  /// North for four cells, round a corner of radius 2, east to (4, 0), then up two blocks in the
  /// twelve cells to (16, 0).
  private static final Map<String, Object> ROAD_MEMBERS =
      Map.of(
          "line",
          List.of(
              new Position(0, 70, 4),
              new Position(0, 70, 0),
              new Position(4, 70, 0),
              new Position(16, 72, 0)),
          "radius",
          List.of(2L, 0L),
          "width",
          3L);

  @Test
  void givesAStationForEachCellOfTheCurvedLineAtItsHeight() {
    var problem = problem(ROAD_MEMBERS);

    HostLine road = HostLine.read(problem, ROAD);

    List<Position> expected =
        new ArrayList<>(
            List.of(
                new Position(0, 70, 4),
                new Position(0, 70, 3),
                new Position(0, 70, 2),
                new Position(0, 70, 1),
                new Position(1, 70, 1),
                new Position(1, 70, 0),
                new Position(2, 70, 0),
                new Position(3, 70, 0),
                new Position(4, 70, 0),
                new Position(5, 70, 0),
                new Position(6, 70, 0),
                new Position(7, 71, 0),
                new Position(8, 71, 0),
                new Position(9, 71, 0),
                new Position(10, 71, 0),
                new Position(11, 71, 0),
                new Position(12, 71, 0),
                new Position(13, 72, 0),
                new Position(14, 72, 0),
                new Position(15, 72, 0),
                new Position(16, 72, 0)));
    assertEquals(expected, road.stations());
    assertEquals(ROAD_MEMBERS.get("line"), road.corners());
    assertEquals(expected.size(), road.line().stations().size());
  }

  @Test
  void givesEachColumnUnderTheDeckTheHeightSquareAcrossFromIt() {
    var problem = problem(ROAD_MEMBERS);

    List<Position> roadway = HostLine.read(problem, ROAD).roadway();

    for (long x = 4; x <= 16; x++) {
      long height = x <= 6 ? 70 : x <= 12 ? 71 : 72;
      for (long z = -1; z <= 1; z++) {
        var column = new Position(x, height, z);
        assertEquals(
            List.of(column),
            roadway.stream()
                .filter(cell -> cell.x() == column.x() && cell.z() == column.z())
                .toList());
      }
    }
    assertFalse(roadway.stream().anyMatch(cell -> cell.x() == -1 && cell.z() == -1));
  }

  @Test
  void refusesAnElementWithNoLineAndSaysSo() {
    var problem = problem(Map.of("width", 3L));

    var refused = assertThrows(HostLine.Refusal.class, () -> HostLine.read(problem, ROAD));

    assertEquals("The element road has no line.", refused.getMessage());
  }

  @Test
  void refusesMembersItCannotReadALineFrom() {
    var line = List.of(new Position(0, 70, 4), new Position(0, 71, 0), new Position(12, 71, 0));

    assertRefused(
        Map.of("line", line, "radius", List.of(), "width", 3L),
        "needs one radius for each inner corner");
    assertRefused(Map.of("line", line, "radius", List.of(2L), "width", 3L), "curves and climbs");
    assertRefused(Map.of("line", line, "radius", List.of(0L), "width", 4L), "needs an odd width");
    assertRefused(Map.of("line", line, "radius", List.of(0L)), "has no width");
    assertRefused(
        Map.of("line", line.subList(0, 1), "width", 3L), "has a line of fewer than two corners");
    assertRefused(Map.of("line", line, "radius", List.of(40L), "width", 3L), "cannot be laid");
  }

  @Test
  void takesAnOmittedRadiusAsSharpCorners() {
    // Climbing into the corner and out of it is only allowed when it is sharp.
    var line = List.of(new Position(0, 70, 0), new Position(6, 71, 0), new Position(6, 72, 6));

    List<Position> stations = read(Map.of("line", line, "width", 1L)).stations();

    assertEquals(
        List.of(
            new Position(0, 70, 0),
            new Position(1, 70, 0),
            new Position(2, 70, 0),
            new Position(3, 71, 0),
            new Position(4, 71, 0),
            new Position(5, 71, 0),
            new Position(6, 71, 0),
            new Position(6, 71, 1),
            new Position(6, 71, 2),
            new Position(6, 72, 3),
            new Position(6, 72, 4),
            new Position(6, 72, 5),
            new Position(6, 72, 6)),
        stations);
  }

  @Test
  void refusesAHostWithNoRadiusMember() {
    var line = List.of(new Position(0, 70, 0), new Position(3, 70, 0));

    assertRefused(Map.of("line", line, "radius", UNDECLARED, "width", 1L), "has no radius member");
  }

  @Test
  void refusesALineThatMissesASharpCorner() {
    var line = List.of(new Position(0, 70, 0), new Position(0, 70, 4), new Position(1, 70, 2));

    assertRefused(
        Map.of("line", line, "radius", List.of(0L), "width", 1L), "misses its corner at 0, 4");
  }

  @Test
  void refusesACurveThatAClimbFollows() {
    var line = List.of(new Position(0, 70, 4), new Position(0, 70, 0), new Position(12, 71, 0));

    assertRefused(
        Map.of("line", line, "radius", List.of(2L), "width", 3L),
        "both curves and climbs at corner 2");
  }

  @Test
  void takesARadiusOnAStraightCornerAsNoCurve() {
    var line = List.of(new Position(0, 70, 0), new Position(6, 70, 0), new Position(18, 72, 0));

    List<Position> stations =
        read(Map.of("line", line, "radius", List.of(4L), "width", 1L)).stations();

    assertEquals(19, stations.size());
    for (int x = 0; x <= 18; x++) {
      long height = x <= 8 ? 70 : x <= 14 ? 71 : 72;
      assertEquals(new Position(x, height, 0), stations.get(x));
    }
  }

  @Test
  void roundsTheHalvesOfAFallingRunUp() {
    var line = List.of(new Position(0, 70, 0), new Position(12, 68, 0));

    List<Position> stations = read(Map.of("line", line, "width", 1L)).stations();

    for (int x = 0; x <= 12; x++) {
      // Stations 3 and 9 are half a block and a block and a half down.
      long height = x <= 3 ? 70 : x <= 9 ? 69 : 68;
      assertEquals(new Position(x, height, 0), stations.get(x));
    }
  }

  @Test
  void findsHeightsBetweenTheFarthestCornersWithoutOverflowing() {
    var line = List.of(new Position(0, Long.MIN_VALUE, 0), new Position(2, Long.MAX_VALUE, 0));

    HostLine road = HostLine.read(element(Map.of("line", line, "width", 1L)));

    // Half way is half a block below 0, which goes up.
    assertEquals(
        List.of(
            new Position(0, Long.MIN_VALUE, 0),
            new Position(1, 0, 0),
            new Position(2, Long.MAX_VALUE, 0)),
        road.stations());
  }

  @Test
  void givesTheEarlierOfTwoStationsAsNear() {
    var column = new Position(0, 0, 0);

    assertEquals(
        3, HostLine.nearest(column, Map.of(new Position(-2, 0, 0), 9, new Position(2, 0, 0), 3)));
    assertEquals(
        3, HostLine.nearest(column, Map.of(new Position(-2, 0, 0), 3, new Position(2, 0, 0), 9)));
    // As near, but one ring farther out than the other.
    assertEquals(
        2, HostLine.nearest(column, Map.of(new Position(3, 0, 4), 8, new Position(5, 0, 0), 2)));
  }

  @Test
  void givesANearerStationInAFartherRing() {
    var stations = Map.of(new Position(3, 0, 3), 1, new Position(4, 0, 0), 5);

    assertEquals(5, HostLine.nearest(new Position(0, 0, 0), stations));
  }

  @Test
  void listsTheRoadwayInOrderOfXAndThenZ() {
    var line = List.of(new Position(0, 70, 0), new Position(2, 70, 0));

    List<Position> roadway = read(Map.of("line", line, "width", 3L)).roadway();

    assertEquals(
        List.of(
            new Position(0, 70, -1),
            new Position(0, 70, 0),
            new Position(0, 70, 1),
            new Position(1, 70, -1),
            new Position(1, 70, 0),
            new Position(1, 70, 1),
            new Position(2, 70, -1),
            new Position(2, 70, 0),
            new Position(2, 70, 1)),
        roadway);
  }

  @Test
  void keepsTheRoadwayLevelThroughACurveBetweenTwoClimbs() {
    // Up two blocks going north, level round the corner, and up two more going east.
    var line =
        List.of(
            new Position(0, 68, 20),
            new Position(0, 70, 8),
            new Position(0, 70, 0),
            new Position(8, 70, 0),
            new Position(20, 72, 0));

    List<Position> roadway =
        read(Map.of("line", line, "radius", List.of(0L, 4L, 0L), "width", 3L)).roadway();

    int north = 0;
    int curve = 0;
    int east = 0;
    for (Position cell : roadway) {
      if (cell.z() >= 8) {
        assertEquals(cell.z() >= 18 ? 68 : cell.z() >= 12 ? 69 : 70, cell.y(), cell.toString());
        north++;
      } else if (cell.x() >= 8) {
        assertEquals(cell.x() <= 10 ? 70 : cell.x() <= 16 ? 71 : 72, cell.y(), cell.toString());
        east++;
      } else {
        assertEquals(70, cell.y(), cell.toString());
        curve++;
      }
    }
    assertEquals(39, north);
    assertEquals(39, east);
    assertTrue(curve > 0);
  }

  @Test
  void refusesAHostThatReachesOutsideTheSite() {
    var far = List.of(new Position(0, 70, 0), new Position(30_000_000, 70, 0));
    var high = List.of(new Position(0, 128, 0), new Position(4, 128, 0));
    var line = List.of(new Position(0, 70, 0), new Position(4, 70, 0));

    assertRefused(Map.of("line", far, "width", 3L), "corner 2 of its line outside the site");
    assertRefused(Map.of("line", high, "width", 3L), "corner 1 of its line outside the site");
    assertRefused(Map.of("line", line, "width", 129L), "129 blocks wide, which is wider");
    assertRefused(
        Map.of("line", line, "width", 1_000_000_000_000_001L), "which is wider than the site");
    assertEquals(5 * 127, read(Map.of("line", line, "width", 127L)).roadway().size());
  }

  private static HostLine read(Map<String, Object> members) {
    return HostLine.read(problem(members), ROAD);
  }

  private static void assertRefused(Map<String, Object> members, String reason) {
    var problem = problem(members);

    var refused = assertThrows(HostLine.Refusal.class, () -> HostLine.read(problem, ROAD));

    assertEquals(true, refused.getMessage().contains(reason), refused.getMessage());
  }

  /// An element with these members. It answers for a member left out, and for one its kind does not
  /// declare, as the Engine does.
  private static Element element(Map<String, Object> members) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) -> {
              if (method.getName().equals("name")) {
                return ROAD;
              }

              Object value = members.get(((Name) arguments[0]).text());
              if (value == null) {
                throw new IllegalStateException("the design left the member out");
              }
              if (value == UNDECLARED) {
                throw new IllegalArgumentException("no such member");
              }
              return value;
            });
  }

  /// A problem over the site whose target names one element with these members.
  private static Problem problem(Map<String, Object> members) {
    Element road = element(members);
    return (Problem)
        Proxy.newProxyInstance(
            Problem.class.getClassLoader(),
            new Class<?>[] {Problem.class},
            (_, method, arguments) -> {
              if (method.getName().equals("bounds")) {
                return SITE;
              }
              assertEquals("named", method.getName());
              assertEquals(ROAD, arguments[0]);
              return road;
            });
  }
}
