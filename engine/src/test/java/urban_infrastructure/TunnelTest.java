package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.read.Read;
import org.junit.jupiter.api.Test;

final class TunnelTest {
  private static ElementKind tunnel() {
    var kinds = new ArrayList<ElementKind>();
    var registry =
        (Registry)
            Proxy.newProxyInstance(
                Registry.class.getClassLoader(),
                new Class<?>[] {Registry.class},
                (_, method, arguments) -> {
                  if (method.getName().equals("elementKind")) {
                    kinds.add((ElementKind) arguments[0]);
                  }
                  return null;
                });
    Tunnel.register(registry);
    return kinds.getFirst();
  }

  /// An element of a tunnel that names two things it crosses, each digest a byte that says which
  /// member and place it was asked for at.
  private static Element crossing(int count) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "digest" -> digest(1);
                  case "dataFileDigest" -> digest(2);
                  case "has" -> ((Name) arguments[0]).text().equals("crosses") && count > 0;
                  case "count" -> count;
                  case "digestOf" ->
                      arguments.length == 2 ? digest(10 + (Integer) arguments[1]) : digest(3);
                  default -> throw new AssertionError(method.getName());
                });
  }

  private static ByteBuffer digest(int value) {
    var bytes = new byte[32];
    bytes[0] = (byte) value;
    return ByteBuffer.wrap(bytes).asReadOnlyBuffer();
  }

  private static List<String> told(SolvedInputs inputs) {
    var told = new ArrayList<String>();
    for (int i = 0; i < inputs.size(); i++) {
      told.add(inputs.member(i).text() + " " + inputs.index(i) + " " + inputs.digest(i).get(0));
    }
    return told;
  }

  @Test
  void addsItsOwnMembersToTheSharedOnes() {
    List<String> members = tunnel().members().stream().map(Member::name).map(Name::text).toList();

    assertEquals(
        List.of(
            "path",
            "radius",
            "carries",
            "from",
            "to",
            "from_at",
            "to_at",
            "max_grade",
            "keep",
            "type",
            "kit",
            "section",
            "remove",
            "clear_width",
            "min_cover",
            "crosses",
            "guard",
            "solved",
            "formation"),
        members);
  }

  @Test
  void declaresTheReadOfEachElementItCrosses() {
    assertEquals(
        List.of(
            StructureMembers.CARRIED,
            StructureMembers.TYPED,
            new Read.OfDigest(Tunnel.CROSSES.name())),
        tunnel().reads());
  }

  @Test
  void isSolvedFromEachThingItCrossesAtItsPlace() {
    assertEquals(
        List.of("type 0 3", "kit 0 2", "crosses 0 10", "crosses 1 11"),
        told(Tunnel.inputs(crossing(2))));
    assertEquals(List.of("type 0 3", "kit 0 2"), told(Tunnel.inputs(crossing(0))));
  }
}
