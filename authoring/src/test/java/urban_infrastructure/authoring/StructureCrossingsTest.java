package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.Tunnel;

/// What `StructureCrossings.blocks` answers in a solve whose component doesn't register the kind of
/// the element crossed, as another component's trial of a bridge is.
final class StructureCrossingsTest {
  /// The cell of the example's solved file that a part of the earth is made of.
  private static final Position GROUND = new Position(103, 61, -19);

  private static final Position LAMP = new Position(101, 69, -23);

  /// The cell that the example's solved file clears.
  private static final Position CLEARED = new Position(103, 60, -19);

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());
  private static final BlockState BRICKS = SolvedExample.BRICKS;

  @Test
  void anElementWhoseFileDoesNotReadHasNoBlocks() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.roadFiles.put("solved", SolvedExample.write());
    site.engine =
        _ -> {
          throw new IllegalArgumentException("The forms cannot be laid.");
        };
    assertEquals(Optional.empty(), unread(site));

    site.roadFiles.remove("solved");
    site.engine = StructureCrossingsTest::cellsAlone;
    assertEquals(Optional.empty(), unread(site));
  }

  private static Optional<StructureCrossings.Blocks> unread(BridgeSite site) {
    return StructureCrossings.blocks(site.problem(), new Name("road"), Supports.Below.Kind.BUILT);
  }

  @Test
  void blocksAreTheBridgesOwnWhereTheSolvingComponentHasNoTunnelKind() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.laneName = "bore";
    site.road.put("line", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.road.put("width", 3L);
    site.bridge.put("crosses", List.of("road", "bore"));
    site.roadFiles.put("solved", SolvedExample.write());
    site.laneFiles.put("solved", SolvedExample.write());
    site.engine = StructureCrossingsTest::cellsOfTheExample;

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
    assertEquals(AIR, tunnel.shown().get(CLEARED));
    assertEquals(blocks(bridge, "bore", Supports.Below.Kind.BUILT), tunnel);
    assertThrows(
        IllegalArgumentException.class, () -> blocks(foreign, "bore", Supports.Below.Kind.WATER));
  }

  @Test
  void theSurfaceAndTheWaterOfARoadwayAreNotBuiltAndASetCellShowsOverAClearedOne() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", List.of(new Position(0, 64, 20), new Position(40, 64, 20)));
    site.road.put("width", 3L);
    site.roadFiles.put("solved", SolvedExample.write());
    var surface = new Position(20, 64, 20);
    var water = new Position(101, 70, -23);
    var set =
        Map.of(
            surface, BRICKS,
            water, new BlockState("minecraft:water", Map.of()),
            CLEARED, BRICKS);
    site.engine =
        forms -> {
          var cells = new LinkedHashMap<>(cellsAlone(forms).cells());
          set.forEach((at, state) -> cells.put(at, new LoweredCell(state, Optional.empty())));
          return new Lowered(cells, Map.of());
        };

    var road = blocks(site.problem(), "road", Supports.Below.Kind.ROADWAY);
    var structure = blocks(site.problem(), "road", Supports.Below.Kind.BUILT);
    assertEquals(Set.of(CLEARED, LAMP), Set.copyOf(road.built()));
    assertEquals(Set.of(CLEARED, LAMP, GROUND, surface, water), Set.copyOf(structure.built()));
    assertEquals(BRICKS, road.shown().get(CLEARED));
  }

  @Test
  void aNeighborsBlockWhereATunnelClearsReadsAsAirAndIsKeptOffAsTheNeighbors() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.laneName = "bore";
    site.bridge.put("crosses", List.of("bore"));
    site.bridge.put("beside", List.of("road"));
    site.peers.put("bore", Map.of());
    site.peers.put("road", Map.of());
    site.laneFiles.put("solved", SolvedExample.write());
    // The neighbor's file is the example's with a block where the tunnel clears.
    var cells = new ArrayList<>(SolvedExample.cells());
    cells.removeIf(cell -> cell.at().equals(CLEARED));
    cells.add(new SolvedCell(CLEARED, null, SolvedExample.BEAM));
    site.roadFiles.put(
        "solved",
        SolvedWriter.write(
            SolvedExample.REVISION,
            SolvedExample.inputs(),
            SolvedExample.formation(),
            SolvedExample.line(),
            cells,
            SolvedExample.carried(),
            SolvedExample.drawing()));
    site.engine = StructureCrossingsTest::cellsOfTheExample;
    // The neighbor stands.
    site.blocks.put(CLEARED, BRICKS.block());

    Problem problem = site.problem();
    BridgeDesign design = BridgeDesign.read(problem, problem.world());
    var tunnel = blocks(problem, "bore", Supports.Below.Kind.BUILT);
    assertEquals(AIR, tunnel.shown().get(CLEARED));
    assertEquals(AIR, StructureBlocks.block(design.world(), CLEARED).orElseThrow());
    assertEquals(AIR, design.theirs().get(CLEARED));
    assertTrue(design.walls().contains(CLEARED));
    assertTrue(
        design.crossed().stream()
            .anyMatch(below ->
                below.kind() == Supports.Below.Kind.BESIDE && below.cells().contains(CLEARED)));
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

  /// The example's sweep has braces, which the site cannot lay, so of the example only the parts
  /// are laid. The bridge's own forms have none.
  private static Lowering cellsOfTheExample(List<Form> forms) {
    return forms.getFirst() instanceof Form.Sweep sweep && !sweep.braces().isEmpty()
        ? cellsAlone(forms)
        : BridgeSite.lower(forms);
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
