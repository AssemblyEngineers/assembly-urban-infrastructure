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

/// What the tool that places bridges does as the tool of a tunnel.
final class TunnelToolTest {
  private static final List<Position> PATH =
      List.of(new Position(0, 64, 0), new Position(40, 64, 0));

  private static ToolDeclaration declared() {
    var tools = new ArrayList<ToolDeclaration>();
    TunnelTool.register(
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

  private static Session onNewTunnel() {
    return declared().tool().scratch(new Name("tunnel"), new Name("tube"));
  }

  /// A session on a tunnel that writes these members.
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

  private static List<String> written(Session session) {
    return session.commit().edits().stream()
        .map((Edit edit) -> edit.member().text() + " = " + edit.text())
        .toList();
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

  @Test
  void isAnOpenPathOfTheKindTunnelThatCanPickARoad() {
    ToolDeclaration tool = declared();

    assertEquals(new Name("tunnel"), tool.name());
    assertEquals(List.of(new Name("tunnel")), tool.kinds());
    assertEquals(
        List.of(new Pick(new Name("road"), List.of(new Name("road")), 0, 1)), tool.picks());
    assertEquals(List.of(new ToolRange(new Name("stations"))), tool.ranges());
    assertEquals(new SequenceGesture(2, LaidLine.MAX_CORNERS, false), tool.gesture().orElseThrow());
  }

  @Test
  void writesThePathAndAClearWidthForANewTunnel() {
    assertEquals(List.of("path = [[0,64,0],[40,64,0]]", "clear_width = 5"), draw(onNewTunnel()));
  }

  @Test
  void writesOnlyThePathForATunnelThatCanHaveAWidthAlready() {
    var path = List.of("path = [[0,64,0],[40,64,0]]");

    assertEquals(path, draw(begin(Map.of("path", PATH, "clear_width", 7L))));
    assertEquals(path, draw(begin(Map.of("path", PATH, "type", new Name("wide_bore")))));
  }

  @Test
  void givesAClearWidthToASavedTunnelThatHasNone() {
    var session = begin(Map.of("path", PATH, "section", new Name("bore")));

    assertEquals(List.of("path = [[0,64,0],[40,64,0]]", "clear_width = 5"), draw(session));
  }

  @Test
  void writesTheRoadWithNoWidthForANewTunnelAndThenItsStations() {
    Session session = onNewTunnel();

    pick(session, "main_street");
    assertEquals(List.of("carries = main_street"), written(session));

    range(session, 3, 40);
    assertEquals(List.of("carries = main_street", "from = 3", "to = 40"), written(session));
  }

  @Test
  void writesStationsAsPositionsOnAPickedRoadWithALine() {
    Session session = onNewTunnel();
    session.pickElements(
        new Name("road"),
        List.of(
            host(
                "main_street",
                Map.of("line", List.of(new Position(0, 64, 0), new Position(20, 64, 0))))));

    range(session, 2, 18);

    assertEquals(
        List.of("carries = main_street", "from_at = [2,64,0]", "to_at = [18,64,0]"),
        written(session));
  }

  @Test
  void movesASavedTunnelOntoARoadBesideItsClearWidthAndType() {
    Session session = begin(Map.of("clear_width", 9L, "type", new Name("wide_bore")));

    pick(session, "main_street");

    assertEquals(List.of("carries = main_street"), written(session));
  }

  @Test
  void refusesARoadForATunnelWithALineOfItsOwn() {
    String own = "A tunnel with a path or radius of its own cannot carry a road.";

    assertEquals(own, reason(() -> pick(begin(Map.of("path", PATH)), "main_street")));
    assertEquals(own, reason(() -> pick(begin(Map.of("radius", List.of())), "main_street")));

    Session drawn = onNewTunnel();
    draw(drawn);
    assertEquals(
        "This tunnel has a drawn path, so it cannot carry a road.",
        reason(() -> pick(drawn, "main_street")));
  }

  @Test
  void refusesAPathForATunnelThatIsOnARoad() {
    Session saved = begin(Map.of("carries", new Name("main_street")));
    assertThrows(ToolInputRefused.class, () -> draw(saved));

    Session picked = onNewTunnel();
    pick(picked, "main_street");
    assertThrows(ToolInputRefused.class, () -> draw(picked));
  }

  @Test
  void refusesARoadThatTheTunnelCrossesAndAnEmptyPickForOneOnARoad() {
    assertEquals(
        "This tunnel crosses that road, so it cannot carry it.",
        reason(() -> pick(begin(Map.of("crosses", List.of(new Name("street")))), "street")));
    assertEquals(
        "The tool cannot take away what this tunnel carries. Pick another road to replace it.",
        reason(() ->
            begin(Map.of("carries", new Name("main_street"))).pick(new Name("road"), List.of())));
  }
}
