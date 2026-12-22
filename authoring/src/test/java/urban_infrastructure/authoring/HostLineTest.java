package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Reads a road as a structure's solver does: through the solve's target, by the name it gives.
final class HostLineTest {
  private static final Name ROAD = new Name("road");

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

  private static void assertRefused(Map<String, Object> members, String reason) {
    var problem = problem(members);

    var refused = assertThrows(HostLine.Refusal.class, () -> HostLine.read(problem, ROAD));

    assertEquals(true, refused.getMessage().contains(reason), refused.getMessage());
  }

  /// A problem whose target names one element with these members. A member left out reads as the
  /// Engine reads one that the element's kind does not declare.
  private static Problem problem(Map<String, Object> members) {
    Element road =
        (Element)
            Proxy.newProxyInstance(
                Element.class.getClassLoader(),
                new Class<?>[] {Element.class},
                (_, method, arguments) -> {
                  if (method.getName().equals("name")) {
                    return ROAD;
                  }

                  Object value = members.get(((Name) arguments[0]).text());
                  if (value == null) {
                    throw new IllegalArgumentException("no such member");
                  }
                  return value;
                });

    return (Problem)
        Proxy.newProxyInstance(
            Problem.class.getClassLoader(),
            new Class<?>[] {Problem.class},
            (_, method, arguments) -> {
              assertEquals("named", method.getName());
              assertEquals(ROAD, arguments[0]);
              return road;
            });
  }
}
