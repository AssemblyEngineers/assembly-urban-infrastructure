package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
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

final class BridgeToolTest {
  private static final List<Position> PATH =
      List.of(new Position(0, 64, 0), new Position(20, 66, 0), new Position(20, 66, 12));

  private static ToolDeclaration declared() {
    var tools = new ArrayList<ToolDeclaration>();
    BridgeTool.register(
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

  /// A session on a bridge that writes these members.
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
                      return switch (method.getName()) {
                        case "has" -> value != null;
                        case "count" -> ((List<?>) value).size();
                        case "element" -> ((List<?>) value).get((int) arguments[1]);
                        default -> value;
                      };
                    }));
  }

  private static List<String> draw(Session session, List<Position> points) {
    session.gesture(new SequenceInput(points));
    return written(session);
  }

  /// A session on a bridge that the design does not have yet.
  private static Session onNewBridge() {
    return declared().tool().scratch(new Name("bridge"), new Name("arch"));
  }

  private static void pick(Session session, String road) {
    session.pick(new Name("road"), List.of(new Name(road)));
  }

  private static void clearPick(Session session) {
    session.pick(new Name("road"), List.of());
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
  void isAnOpenPathOfTheKindBridge() {
    ToolDeclaration tool = declared();

    assertEquals(List.of(new Name("bridge")), tool.kinds());
    assertEquals(new SequenceGesture(2, 1024, false), tool.gesture().orElseThrow());
  }

  @Test
  void writesThePathAndAWidthForANewBridge() {
    Session session = onNewBridge();

    assertEquals(
        List.of("path = [[0,64,0],[20,66,0],[20,66,12]]", "width = 5"), draw(session, PATH));
  }

  @Test
  void writesOnlyThePathForABridgeThatHasItsDeck() {
    for (var members :
        List.of(Map.<String, Object>of("width", 7L), Map.<String, Object>of("section", "deck_7"))) {
      assertEquals(List.of("path = [[0,64,0],[20,66,0],[20,66,12]]"), draw(begin(members), PATH));
    }
  }

  @Test
  void refusesAPathThatTheBridgeCannotTake() {
    Session scratch = onNewBridge();
    var twice = List.of(new Position(0, 64, 0), new Position(0, 70, 0));

    assertThrows(ToolInputRefused.class, () -> draw(scratch, PATH.subList(0, 1)));
    assertThrows(ToolInputRefused.class, () -> draw(scratch, twice));
    assertThrows(ToolInputRefused.class, () -> draw(begin(Map.of("carries", "road")), PATH));
    assertThrows(
        ToolInputRefused.class, () -> draw(begin(Map.of("radius", List.of(0L, 4L))), PATH));
    assertEquals(2, draw(begin(Map.of("radius", List.of(4L))), PATH).size());
    var tooMany = IntStream.range(0, 1025).mapToObj(x -> new Position(x, 64, 0)).toList();
    assertThrows(ToolInputRefused.class, () -> draw(scratch, tooMany));
  }

  @Test
  void dropsTheDrawingWhenItIsCancelled() {
    Session session = onNewBridge();
    session.gesture(new SequenceInput(PATH));

    session.cancel();

    assertEquals(List.of(), session.commit().edits());
  }

  @Test
  void picksAtMostOneRoadAndSetsStations() {
    ToolDeclaration tool = declared();

    assertEquals(
        List.of(new Pick(new Name("road"), List.of(new Name("road")), 0, 1)), tool.picks());
    assertEquals(List.of(new ToolRange(new Name("stations"))), tool.ranges());
  }

  @Test
  void writesTheRoadWithNoWidthForANewBridgeAndThenItsStations() {
    Session session = onNewBridge();

    pick(session, "main_street");
    var picked = written(session);
    range(session, 4, 40);

    assertEquals(List.of("carries = main_street"), picked);
    assertEquals(List.of("carries = main_street", "from = 4", "to = 40"), written(session));
  }

  @Test
  void movesABridgeThatIsOnARoad() {
    var members = Map.<String, Object>of("carries", "road", "width", 7L);
    Session stations = begin(members);
    Session road = begin(members);

    range(stations, 0, 1_048_575);
    pick(road, "other_street");

    assertEquals(List.of("from = 0", "to = 1048575"), written(stations));
    assertEquals(List.of("carries = other_street"), written(road));
  }

  @Test
  void keepsTheStationsWhenAnotherRoadIsPicked() {
    Session session = onNewBridge();
    pick(session, "road");
    range(session, 1, 2);

    pick(session, "other_street");

    assertEquals(List.of("carries = other_street", "from = 1", "to = 2"), written(session));
  }

  @Test
  void refusesStationsThatAreNoStretchOfARoad() {
    Session session = onNewBridge();
    assertThrows(ToolInputRefused.class, () -> range(session, 1, 2));
    pick(session, "road");

    assertThrows(ToolInputRefused.class, () -> range(session, -1, 2));
    assertThrows(ToolInputRefused.class, () -> range(session, 2, 2));
    assertThrows(ToolInputRefused.class, () -> range(session, 3, 2));
    assertThrows(ToolInputRefused.class, () -> range(session, 0, 1_048_576));
    var stations = new Name("stations");
    var half = new Rational(5, 2);
    assertThrows(ToolInputRefused.class, () -> session.range(stations, half, new Rational(9, 1)));
    assertThrows(ToolInputRefused.class, () -> session.range(stations, new Rational(1, 1), half));
    assertThrows(
        ToolInputRefused.class,
        () -> session.range(new Name("width"), new Rational(1, 1), new Rational(2, 1)));
    assertEquals(List.of("carries = road"), written(session));
  }

  @Test
  void refusesThePickOfSomethingElse() {
    Session session = onNewBridge();

    assertThrows(
        ToolInputRefused.class, () -> session.pick(new Name("host"), List.of(new Name("road"))));
    assertThrows(
        ToolInputRefused.class,
        () -> session.pick(new Name("road"), List.of(new Name("a"), new Name("b"))));
    assertEquals(List.of(), written(session));
  }

  @Test
  void takesTheRoadAndItsStationsAwayFromANewBridge() {
    Session session = onNewBridge();
    pick(session, "road");
    range(session, 1, 2);

    clearPick(session);
    var cleared = written(session);

    assertEquals(List.of(), cleared);
    assertThrows(ToolInputRefused.class, () -> range(session, 1, 2));
    pick(session, "road");
    assertEquals(List.of("carries = road", "from = 1", "to = 2"), written(session));
    clearPick(session);
    assertEquals(
        List.of("path = [[0,64,0],[20,66,0],[20,66,12]]", "width = 5"), draw(session, PATH));
  }

  @Test
  void refusesAnEmptyPickForABridgeThatIsOnARoad() {
    Session session = begin(Map.of("carries", "road", "width", 5L));

    assertThrows(ToolInputRefused.class, () -> clearPick(session));
    assertEquals(List.of(), written(session));
  }

  @Test
  void refusesAPathOnceARoadIsPicked() {
    Session session = onNewBridge();
    pick(session, "road");

    assertThrows(ToolInputRefused.class, () -> draw(session, PATH));
    assertEquals(List.of("carries = road"), written(session));
  }

  @Test
  void refusesARoadOnceAPathIsDrawn() {
    Session session = onNewBridge();
    var drawn = draw(session, PATH);

    assertThrows(ToolInputRefused.class, () -> pick(session, "road"));
    assertThrows(ToolInputRefused.class, () -> clearPick(session));
    assertThrows(ToolInputRefused.class, () -> range(session, 1, 2));
    assertEquals(drawn, written(session));
  }

  @Test
  void refusesARoadForABridgeWithAPathOfItsOwn() {
    Session session = begin(Map.of("path", List.of(), "width", 5L));

    assertThrows(ToolInputRefused.class, () -> pick(session, "road"));
    assertThrows(ToolInputRefused.class, () -> clearPick(session));
    assertThrows(ToolInputRefused.class, () -> range(session, 1, 2));
    assertEquals(List.of(), written(session));
  }

  @Test
  void refusesARoadForASavedBridgeThatHasADeckAndNoLine() {
    for (var members :
        List.of(Map.<String, Object>of("width", 7L), Map.<String, Object>of("section", "deck_7"))) {
      Session session = begin(members);

      assertThrows(ToolInputRefused.class, () -> pick(session, "road"));
      assertThrows(ToolInputRefused.class, () -> clearPick(session));
      assertEquals(1, draw(session, PATH).size());
    }
  }

  @Test
  void refusesARoadForASavedBridgeThatHasRadiiAndNoLine() {
    for (var radii : List.of(List.<Long>of(), List.of(4L))) {
      Session session = begin(Map.of("radius", radii));

      assertThrows(ToolInputRefused.class, () -> pick(session, "road"));
      assertThrows(ToolInputRefused.class, () -> clearPick(session));
      assertEquals(2, draw(session, PATH.subList(0, radii.size() + 2)).size());
    }
  }

  @Test
  void refusesAPathForASavedBridgeThatHasAStationAndNoLine() {
    for (var members :
        List.of(Map.<String, Object>of("from", 4L), Map.<String, Object>of("to", 9L))) {
      Session session = begin(members);

      assertThrows(ToolInputRefused.class, () -> draw(session, PATH));
      pick(session, "road");
      assertEquals(List.of("carries = road"), written(session));
    }
    var onItsPath = Map.<String, Object>of("path", List.of(), "from", 4L, "width", 5L);
    assertEquals(1, draw(begin(onItsPath), PATH).size());
  }

  @Test
  void refusesARoadThatTheBridgeCrosses() {
    var crosses = List.of(new Name("canal"), new Name("lane"));
    for (var members :
        List.of(
            Map.<String, Object>of("crosses", crosses),
            Map.<String, Object>of("crosses", crosses, "carries", "road"))) {
      Session session = begin(members);

      assertThrows(ToolInputRefused.class, () -> pick(session, "lane"));
      pick(session, "other_street");
      assertEquals(List.of("carries = other_street"), written(session));
    }
  }
}
