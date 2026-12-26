package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static urban_infrastructure.authoring.BridgeToolTest.host;
import static urban_infrastructure.authoring.BridgeToolTest.reason;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Pick;
import org.assemblyengine.authoring.api.SequenceGesture;
import org.assemblyengine.authoring.api.SequenceInput;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.authoring.api.ToolInputRefused;
import org.assemblyengine.authoring.api.ToolRange;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What the wall's tool does of its own. [BridgeToolTest] holds the rest of the placing that the
/// two tools share.
final class WallToolTest {
  private static final List<Position> PATH =
      List.of(new Position(0, 64, 0), new Position(20, 66, 0), new Position(20, 66, 12));

  private static final String DRAWN = "path = [[0,64,0],[20,66,0],[20,66,12]]";

  private static ToolDeclaration declared() {
    var tools = new ArrayList<ToolDeclaration>();
    WallTool.register(
        (AuthoringRegistry)
            Proxy.newProxyInstance(
                AuthoringRegistry.class.getClassLoader(),
                new Class<?>[] {AuthoringRegistry.class},
                (_, _, arguments) -> {
                  tools.add((ToolDeclaration) arguments[0]);
                  return null;
                }));
    assertEquals(1, tools.size());
    return tools.getFirst();
  }

  /// A session on a wall that the design does not have yet.
  private static Session onNewWall() {
    return declared().tool().scratch(new Name("wall"), new Name("yard"));
  }

  /// A session on a wall that writes these members.
  private static Session begin(Map<String, Object> members) {
    return declared()
        .tool()
        .begin(
            (Element)
                Proxy.newProxyInstance(
                    Element.class.getClassLoader(),
                    new Class<?>[] {Element.class},
                    (_, method, arguments) -> {
                      var value = members.get(((Name) arguments[0]).text());
                      return method.getName().equals("has") ? value != null : value;
                    }));
  }

  private static List<String> draw(Session session) {
    session.gesture(new SequenceInput(PATH));
    return written(session);
  }

  private static void pick(Session session, String road) {
    session.pick(new Name("road"), List.of(new Name(road)));
  }

  private static void range(Session session, long from, long to) {
    session.range(new Name("stations"), new Rational(from, 1), new Rational(to, 1));
  }

  private static List<String> written(Session session) {
    return session.commit().edits().stream()
        .map((Edit edit) -> edit.member().text() + " = " + edit.text())
        .toList();
  }

  @Test
  void placesAWallByAnOpenPathAPickedRoadAndItsStations() {
    ToolDeclaration tool = declared();

    assertEquals(new Name("wall"), tool.name());
    assertEquals(List.of(new Name("wall")), tool.kinds());
    assertEquals(new SequenceGesture(2, 1024, false), tool.gesture().orElseThrow());
    assertEquals(
        List.of(new Pick(new Name("road"), List.of(new Name("road")), 0, 1)), tool.picks());
    assertEquals(List.of(new ToolRange(new Name("stations"))), tool.ranges());
  }

  /// The type, the kit and the height of the top are left to the kind's defaults.
  @Test
  void writesNothingBesideADrawnPath() {
    Session session = onNewWall();

    assertEquals(List.of(DRAWN), draw(session));
  }

  @Test
  void writesWhatANewWallCarriesAndTheStretchAsPositions() {
    Session session = onNewWall();
    var road = host("main_street", Map.of("line", List.of(PATH.get(0), new Position(4, 66, 0))));

    session.pickElements(new Name("road"), List.of(road));
    range(session, 1, 3);

    assertEquals(
        List.of("carries = main_street", "from_at = [1,65,0]", "to_at = [3,66,0]"),
        written(session));
  }

  @Test
  void keepsASavedWallOnItsOwnPath() {
    Session session = begin(Map.of("path", List.of()));

    assertEquals(
        "A wall with a path, radius or top of its own cannot carry a road.",
        reason(() -> pick(session, "main_street")));
    assertThrows(ToolInputRefused.class, () -> range(session, 1, 2));
    assertEquals(List.of(DRAWN), draw(session));
  }

  @Test
  void keepsASavedWallOnItsRoad() {
    Session session = begin(Map.of("carries", "road"));

    assertThrows(ToolInputRefused.class, () -> draw(session));
    assertEquals(
        "The tool cannot take away what this wall carries. Pick another road to replace it.",
        reason(() -> session.pick(new Name("road"), List.of())));
    pick(session, "other_street");
    range(session, 1, 2);
    assertEquals(List.of("carries = other_street", "from = 1", "to = 2"), written(session));
  }

  /// A carried wall ends directly under the deck, so the solver refuses these beside `carries`.
  @Test
  void refusesARoadForASavedWallThatSaysHowHighItIs() {
    for (var members :
        List.of(
            Map.<String, Object>of("top", 1),
            Map.<String, Object>of("top_up", 2L),
            Map.<String, Object>of("top_height", 4L),
            Map.<String, Object>of("radius", List.of()))) {
      Session session = begin(members);

      assertThrows(ToolInputRefused.class, () -> pick(session, "main_street"), members.toString());
      assertEquals(List.of(), written(session));
    }
  }

  @Test
  void takesARoadForASavedWallWhoseOtherMembersStandBesideIt() {
    var members =
        Map.<String, Object>of("returns", 2L, "faces", 0, "max_step", 3L, "section", "wall_face");
    Session session = begin(members);

    pick(session, "main_street");

    assertEquals(List.of("carries = main_street"), written(session));
  }

  @Test
  void refusesAPathOnceARoadIsPickedAndARoadOnceAPathIsDrawn() {
    Session picked = onNewWall();
    pick(picked, "main_street");
    Session drawn = onNewWall();
    draw(drawn);

    assertThrows(ToolInputRefused.class, () -> draw(picked));
    assertEquals(
        "This wall has a drawn path, so it cannot carry a road.",
        reason(() -> pick(drawn, "main_street")));
  }
}
