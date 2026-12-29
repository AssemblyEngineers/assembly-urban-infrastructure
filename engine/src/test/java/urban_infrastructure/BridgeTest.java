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
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.read.Read;
import org.junit.jupiter.api.Test;

final class BridgeTest {
  private final List<ElementKind> kinds = new ArrayList<>();
  private final List<RoleDeclaration> roles = new ArrayList<>();

  private ElementKind bridge() {
    var registry =
        (Registry)
            Proxy.newProxyInstance(
                Registry.class.getClassLoader(),
                new Class<?>[] {Registry.class},
                (_, method, arguments) -> {
                  if (method.getName().equals("elementKind")) {
                    kinds.add((ElementKind) arguments[0]);
                  } else if (method.getName().equals("role")) {
                    roles.add((RoleDeclaration) arguments[0]);
                  }
                  return null;
                });
    StructureRoles.register(registry);
    Bridge.register(registry);
    return kinds.getFirst();
  }

  /// An element of a bridge that names `count` things in one member, each digest a byte that says
  /// which member and place it was asked for at.
  private static Element naming(String member, int count) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "digest" -> digest(1);
                  case "dataFileDigest" -> digest(2);
                  case "has" -> ((Name) arguments[0]).text().equals(member) && count > 0;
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
    List<String> members = bridge().members().stream().map(Member::name).map(Name::text).toList();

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
            "width",
            "span",
            "crosses",
            "beside",
            "in_water",
            "gaps",
            "max_step",
            "solved",
            "formation"),
        members);
  }

  @Test
  void declaresOneRoleForEachClassABridgeMayOwn() {
    bridge();

    assertEquals(
        List.of("body", "surface", "edge", "overlay", "fixture", "ground", "waterway"),
        roles.stream().map(role -> role.name().text()).toList());
    assertEquals(
        List.of(
            SpatialClass.BODY,
            SpatialClass.SURFACE,
            SpatialClass.EDGE,
            SpatialClass.OVERLAY,
            SpatialClass.FIXTURE,
            SpatialClass.EARTH,
            SpatialClass.ENVELOPE),
        roles.stream().map(RoleDeclaration::spatialClass).toList());
    // Only a cell of the waterway may hold the game's water once it is built.
    assertEquals(
        List.of("waterway"),
        roles.stream()
            .filter(RoleDeclaration::runningWater)
            .map(role -> role.name().text())
            .toList());
    // The solved file names a role by its place in this list.
    assertEquals(
        List.of(
            Bridge.BODY,
            Bridge.SURFACE,
            Bridge.EDGE,
            Bridge.OVERLAY,
            Bridge.FIXTURE,
            Bridge.GROUND,
            StructureRoles.WATERWAY),
        StructureRoles.ALL);
  }

  @Test
  void declaresTheReadOfEachElementItNames() {
    assertEquals(
        List.of(
            StructureMembers.CARRIED,
            StructureMembers.TYPED,
            new Read.OfDigest(Bridge.CROSSES.name()),
            new Read.OfDigest(Bridge.BESIDE.name())),
        bridge().reads());
  }

  @Test
  void isSolvedFromEachThingItCrossesAtItsPlace() {
    assertEquals(
        List.of("type 0 3", "kit 0 2", "crosses 0 10", "crosses 1 11"),
        told(Bridge.inputs(naming("crosses", 2))));
    assertEquals(List.of("type 0 3", "kit 0 2"), told(Bridge.inputs(naming("crosses", 0))));
  }

  @Test
  void isSolvedFromEachBridgeItStandsBesideAtItsPlace() {
    assertEquals(
        List.of("type 0 3", "kit 0 2", "beside 0 10", "beside 1 11"),
        told(Bridge.inputs(naming("beside", 2))));
  }
}
