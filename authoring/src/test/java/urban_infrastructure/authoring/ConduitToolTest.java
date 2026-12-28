package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.BridgeToolTest.reason;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.SequenceInput;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What the tool that places bridges does as the tool of a conduit.
final class ConduitToolTest {
  private static final List<Position> PATH =
      List.of(new Position(0, 64, 0), new Position(40, 64, 0));

  private static ToolDeclaration declared() {
    var tools = new ArrayList<ToolDeclaration>();
    ConduitTool.register(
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

  private static Session onNewConduit() {
    return declared().tool().scratch(new Name("conduit"), new Name("main"));
  }

  private static List<String> draw(Session session) {
    session.gesture(new SequenceInput(PATH));
    return session.commit().edits().stream()
        .map((Edit edit) -> edit.member().text() + " = " + edit.text())
        .toList();
  }

  @Test
  void isTheToolOfTheKindConduit() {
    ToolDeclaration tool = declared();

    assertEquals(new Name("conduit"), tool.name());
    assertEquals(List.of(new Name("conduit")), tool.kinds());
  }

  @Test
  void writesThePathAloneForANewConduitSinceItsTypeGivesItsSize() {
    assertEquals(List.of("path = [[0,64,0],[40,64,0]]"), draw(onNewConduit()));
  }

  @Test
  void refusesARoadForAConduitWithALineOfItsOwn() {
    var element =
        (Element)
            Proxy.newProxyInstance(
                Element.class.getClassLoader(),
                new Class<?>[] {Element.class},
                (_, method, arguments) -> {
                  var members = Map.of("path", PATH);
                  var value = members.get(((Name) arguments[0]).text());
                  return method.getName().equals("has") ? value != null : value;
                });
    Session session = declared().tool().begin(element);

    assertEquals(
        "A conduit with a path or radius of its own cannot carry a road.",
        reason(() -> session.pick(new Name("road"), List.of(new Name("main_street")))));
  }
}
