package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.Tunnel;

/// What `StructureCrossings.blocks` answers in a solve whose component doesn't register the kind of
/// the element crossed, as another component's trial of a bridge is.
final class StructureCrossingsTest {
  /// The cell of the example's solved file that a part of the earth is made of.
  private static final Position GROUND = new Position(103, 61, -19);

  private static final Position LAMP = new Position(101, 69, -23);

  @Test
  void blocksAreTheBridgesOwnWhereTheSolvingComponentHasNoTunnelKind() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.laneName = "bore";
    site.road.put("line", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.road.put("width", 3L);
    site.bridge.put("crosses", List.of("road", "bore"));
    site.roadFiles.put("solved", SolvedExample.write());
    site.laneFiles.put("solved", SolvedExample.write());
    // The example's sweep has braces, which the site cannot lay; the bridge's own deck has none.
    site.engine =
        forms ->
            forms.getFirst() instanceof Form.Sweep sweep && !sweep.braces().isEmpty()
                ? cellsAlone(forms)
                : BridgeSite.lower(forms);

    Problem bridge = registering(site.problem(), Set.of(Bridge.KIND, Tunnel.KIND));
    Map<Supports.Below.Kind, List<Position>> solve = new LinkedHashMap<>();
    for (Supports.Below below : BridgeDesign.read(bridge, bridge.world()).crossed()) {
      solve.put(below.kind(), below.cells());
    }

    Problem foreign = registering(site.problem(), Set.of(Bridge.KIND));
    var tunnel = blocks(foreign, "bore", Supports.Below.Kind.BUILT);
    var road = blocks(foreign, "road", Supports.Below.Kind.ROADWAY);
    assertEquals(List.of(LAMP, GROUND), tunnel.built());
    assertEquals(solve.get(Supports.Below.Kind.BUILT), tunnel.built());
    assertEquals(List.of(LAMP), road.built());
    assertEquals(solve.get(Supports.Below.Kind.BLOCKS), road.built());
    assertEquals(blocks(bridge, "bore", Supports.Below.Kind.BUILT), tunnel);
    assertThrows(
        IllegalArgumentException.class, () -> blocks(foreign, "bore", Supports.Below.Kind.WATER));
  }

  private static StructureCrossings.Blocks blocks(
      Problem problem, String element, Supports.Below.Kind kind) {
    return StructureCrossings.blocks(problem, new Name(element), kind).orElseThrow();
  }

  /// The problem of a solve whose component registers these kinds. As the Engine, it refuses to
  /// answer for the elements of any other.
  private static Problem registering(Problem problem, Set<Name> kinds) {
    return (Problem)
        Proxy.newProxyInstance(
            Problem.class.getClassLoader(),
            new Class<?>[] {Problem.class},
            (_, method, arguments) -> {
              if (method.getName().equals("peers")) {
                var kind = (Name) arguments[0];
                if (!kinds.contains(kind)) {
                  throw new IllegalArgumentException("No kind " + kind.text() + " is registered.");
                }
                return kind.equals(Tunnel.KIND)
                    ? List.of(problem.named(new Name("bore")))
                    : List.of();
              }
              try {
                return method.invoke(problem, arguments);
              } catch (InvocationTargetException thrown) {
                throw thrown.getCause();
              }
            });
  }

  /// The blocks of the example's parts, without its sweep.
  private static Lowered cellsAlone(List<Form> forms) {
    var cells = new LinkedHashMap<Position, LoweredCell>();
    for (Form form : forms) {
      if (form instanceof Form.Cells placed) {
        placed
            .parts()
            .forEach(
                (at, part) -> cells.put(at, new LoweredCell(part.content(), Optional.of(part))));
      }
    }
    return new Lowered(cells, Map.of());
  }
}
