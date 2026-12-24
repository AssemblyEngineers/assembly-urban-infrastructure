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
import org.assemblyengine.authoring.api.SequenceGesture;
import org.assemblyengine.authoring.api.SequenceInput;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.authoring.api.ToolInputRefused;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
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
                    (_, method, arguments) ->
                        method.getName().equals("has")
                            ? members.containsKey(((Name) arguments[0]).text())
                            : members.get(((Name) arguments[0]).text())));
  }

  private static List<String> draw(Session session, List<Position> points) {
    session.gesture(new SequenceInput(points));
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
    Session session = declared().tool().scratch(new Name("bridge"), new Name("arch"));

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
    Session scratch = declared().tool().scratch(new Name("bridge"), new Name("arch"));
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
    Session session = declared().tool().scratch(new Name("bridge"), new Name("arch"));
    session.gesture(new SequenceInput(PATH));

    session.cancel();

    assertEquals(List.of(), session.commit().edits());
  }
}
