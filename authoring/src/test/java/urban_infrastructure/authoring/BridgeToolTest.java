package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Pick;
import org.assemblyengine.authoring.api.RangeLine;
import org.assemblyengine.authoring.api.SequenceGesture;
import org.assemblyengine.authoring.api.SequenceInput;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.State;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.authoring.api.ToolInputRefused;
import org.assemblyengine.authoring.api.ToolRange;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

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

  /// An element as the Engine hands it to a pick, which refuses to read a member it leaves out.
  static Element host(String name, Map<String, Object> members) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) -> {
              if (method.getName().equals("name")) return new Name(name);
              var value = members.get(((Name) arguments[0]).text());
              if (value == null) throw new IllegalStateException("omitted");
              return value;
            });
  }

  /// A road whose line has these corners and no inner radius written.
  private static Element road(Position... corners) {
    return host("main_street", Map.of("line", List.of(corners)));
  }

  private static State pickElements(Session session, Element... elements) {
    return session.pickElements(new Name("road"), List.of(elements));
  }

  private static List<RangeLine> line(Position... stations) {
    return List.of(new RangeLine(new Name("stations"), 0, List.of(stations)));
  }

  /// The reason that a refused input gives.
  static String reason(Executable input) {
    return assertThrows(ToolInputRefused.class, input).text().orElseThrow();
  }

  @Test
  void givesTheStationsOfAPickedRoadAsALineAndKeepsItOverARange() {
    Session session = onNewBridge();
    var climbing = road(new Position(0, 64, 0), new Position(4, 66, 0));
    var stations =
        line(
            new Position(0, 64, 0),
            new Position(1, 65, 0),
            new Position(2, 65, 0),
            new Position(3, 66, 0),
            new Position(4, 66, 0));

    assertEquals(stations, pickElements(session, climbing).lines());
    assertEquals(List.of("carries = main_street"), written(session));
    range(session, 1, 3);
    assertEquals(stations, session.state().lines());
  }

  @Test
  void showsTheCellsOfARoundedRoadAlongItsArc() {
    var corners =
        List.of(new Position(0, 64, 0), new Position(10, 64, 0), new Position(10, 64, 10));
    var rounded = host("main_street", Map.of("line", corners, "radius", List.of(4L)));
    var cells = LaidLine.of(corners, List.of(0L, 4L, 0L)).stations();

    var shown = pickElements(onNewBridge(), rounded).lines().getFirst().cells();

    assertEquals(cells, shown);
    assertFalse(shown.contains(corners.get(1)));
  }

  @Test
  void showsALineOfAsManyStationsAsItCanHold() {
    var fits = road(new Position(0, 64, 0), new Position(65_535, 64, 0));
    var over = road(new Position(0, 64, 0), new Position(65_536, 64, 0));
    // Its corners are 80,000 blocks apart along x and z, and its arc cuts that to about 63,000.
    var cutShort = bend(20_000, 20_000);
    // Its ends are 60,000 blocks apart, but it goes out and back over about 119,000.
    var stillOver = bend(30_000, 1_000);

    assertEquals(65_536, pickElements(onNewBridge(), fits).lines().getFirst().cells().size());
    assertEquals(List.of(), pickElements(onNewBridge(), over).lines());
    assertEquals(1, pickElements(onNewBridge(), cutShort).lines().size());
    assertEquals(List.of(), pickElements(onNewBridge(), stillOver).lines());
  }

  /// A level road that runs `leg` blocks out along x and z, and as far back along z, with one arc.
  private static Element bend(int leg, long radius) {
    var corners =
        List.of(new Position(0, 64, 0), new Position(leg, 64, leg), new Position(2 * leg, 64, 0));
    return host("main_street", Map.of("line", corners, "radius", List.of(radius)));
  }

  @Test
  void showsNoLineOnceTheRoadIsClearedOrPickedByName() {
    var flat = road(new Position(0, 64, 0), new Position(4, 64, 0));
    Session cleared = onNewBridge();
    pickElements(cleared, flat);
    Session named = onNewBridge();
    pickElements(named, flat);

    assertEquals(List.of(), pickElements(cleared).lines());
    pick(named, "other_street");

    assertEquals(List.of(), named.state().lines());
    assertEquals(List.of("carries = other_street"), written(named));
  }

  @Test
  void picksARoadThatGivesNoLineAndShowsNone() {
    var unreadable =
        List.of(
            host("main_street", Map.of()),
            road(new Position(0, 64, 0)),
            road(new Position(0, 64, 0), new Position(2_000_000, 64, 0)),
            road(new Position(0, 40_000_000, 0), new Position(4, 64, 0)),
            road(new Position(0, 64, 0), new Position(70_000, 64, 0)),
            road(new Position(0, 64, 0), new Position(8, 64, 0), new Position(0, 64, 0)));
    for (Element host : unreadable) {
      Session session = onNewBridge();

      assertEquals(List.of(), pickElements(session, host).lines());
      assertEquals(List.of("carries = main_street"), written(session));
    }
  }

  @Test
  void saysWhyARoadCannotBePicked() {
    var flat = road(new Position(0, 64, 0), new Position(4, 64, 0));
    var crossing = Map.<String, Object>of("crosses", List.of(new Name("main_street")));
    Session drawn = onNewBridge();
    draw(drawn, PATH);

    assertEquals(
        "A bridge with a path, width, section or radius of its own cannot carry a road.",
        reason(() -> pickElements(begin(Map.of("width", 7L)), flat)));
    assertEquals(
        "This bridge has a drawn path, so it cannot carry a road.",
        reason(() -> pickElements(drawn, flat)));
    assertEquals(
        "The tool cannot take away what this bridge carries. Pick another road to replace it.",
        reason(() -> clearPick(begin(Map.of("carries", "road")))));
    assertEquals(
        "This bridge crosses that road, so it cannot carry it.",
        reason(() -> pickElements(begin(crossing), flat)));
    assertEquals(List.of(), drawn.state().lines());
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
  void dropsTheStationsOfOneRoadWhenAnotherIsPicked() {
    Session session = onNewBridge();
    pick(session, "road");
    range(session, 1, 2);
    pick(session, "road");
    var again = written(session);
    clearPick(session);

    pick(session, "other_street");

    assertEquals(List.of("carries = road", "from = 1", "to = 2"), again);
    assertEquals(List.of("carries = other_street"), written(session));
    range(session, 3, 4);
    pick(session, "other_street");
    assertEquals(List.of("carries = other_street", "from = 3", "to = 4"), written(session));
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
