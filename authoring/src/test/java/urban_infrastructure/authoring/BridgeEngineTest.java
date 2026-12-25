package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.ReportDeclaration;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Engine;

/// What the Engine part does with what a bridge's solver saved.
final class BridgeEngineTest {
  /// What the component registers, whose name is the bridge's.
  private static <T> T registered(Class<T> type) {
    var found = new ArrayList<Object>();
    new Engine()
        .register(
            (Registry)
                Proxy.newProxyInstance(
                    Registry.class.getClassLoader(),
                    new Class<?>[] {Registry.class},
                    (_, _, arguments) -> {
                      found.addAll(List.of(arguments));
                      return null;
                    }));
    return found.stream()
        .filter(type::isInstance)
        .map(type::cast)
        .filter(one ->
            one instanceof ReportDeclaration report
                ? report.kind().text().equals("bridge")
                : ((ElementKind) one).name().text().equals("bridge"))
        .findFirst()
        .orElseThrow();
  }

  /// Cells of a plan: a block at each cell it is given, in a row along x, and none where a block is
  /// null.
  private static Facet cells(BlockState... states) {
    return (Facet)
        Proxy.newProxyInstance(
            Facet.class.getClassLoader(),
            new Class<?>[] {Facet.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "isEmpty" -> states.length == 0;
                  case "bounds" ->
                      new Box(new Position(0, 0, 0), new Position(states.length, 0, 0));
                  case "sets" -> {
                    long x = ((Position) arguments[0]).x();
                    yield x < states.length && states[(int) x] != null;
                  }
                  case "content" -> states[(int) ((Position) arguments[0]).x()];
                  default -> throw new AssertionError(method.getName());
                });
  }

  private static BlockState block(String block) {
    return new BlockState(block, Map.of());
  }

  /// What a plan replaces: a block at each cell it is given, in a row along x.
  private static Facet replaced(String... blocks) {
    return (Facet)
        Proxy.newProxyInstance(
            Facet.class.getClassLoader(),
            new Class<?>[] {Facet.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "isEmpty" -> blocks.length == 0;
                  case "bounds" ->
                      new Box(new Position(0, 0, 0), new Position(blocks.length, 0, 0));
                  case "sets" -> ((Position) arguments[0]).x() < blocks.length;
                  case "content" ->
                      new BlockState(blocks[(int) ((Position) arguments[0]).x()], Map.of());
                  default -> throw new AssertionError(method.getName());
                });
  }

  private static String counts(Element bridge, Facet taken) {
    var report =
        (Report.Obj)
            registered(ReportDeclaration.class).contributor().contribute(bridge, taken, taken);
    return report.members().entrySet().stream()
        .map(member -> member.getKey() + " " + ((Report.Int) member.getValue()).integer())
        .collect(Collectors.joining(", "));
  }

  /// A bridge 40 long with no room under it for a pier, so that all four are left out.
  private static BridgeSite overAKeptStretch() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("keep", List.of(new Box(new Position(3, 38, -4), new Position(37, 45, 4))));
    return site;
  }

  private static void save(BridgeSite site, Solution solution) {
    site.files.put("solved", solution.data());
    site.files.put("formation", solution.others().getFirst().data());
  }

  @Test
  void countsNoAirOfAnyKindAsABlockTakenAway() {
    BridgeSite kept = overAKeptStretch();
    save(kept, kept.solved());

    String counted =
        counts(
            kept.problem().element(),
            replaced(
                "minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:dirt"));

    assertTrue(counted.startsWith("blocks_removed 1,"), counted);
  }

  @Test
  void countsTheWaterCellsThatHoldNoWaterAfterThePlan() {
    BridgeSite kept = overAKeptStretch();
    save(kept, kept.solved());
    BlockState water = block("minecraft:water");
    var wall = new BlockState("minecraft:stone_brick_wall", Map.of("waterlogged", "true"));
    var fence = new BlockState("minecraft:oak_fence", Map.of("waterlogged", "true"));
    BlockState stone = block("minecraft:stone");

    // In turn: water and seagrass under stone, water that a waterlogged wall keeps, two waterlogged
    // fences under stone, stone under water, water cleared to air, which no element owns, air under
    // stone, and the other blocks that are always water under stone.
    Facet replaced =
        cells(
            water,
            block("minecraft:seagrass"),
            water,
            fence,
            fence,
            stone,
            water,
            block("minecraft:air"),
            block("minecraft:kelp"),
            block("minecraft:kelp_plant"),
            block("minecraft:bubble_column"),
            block("minecraft:tall_seagrass"));
    Facet planned =
        cells(stone, stone, wall, stone, stone, water, null, stone, stone, stone, stone, stone);
    var report =
        (Report.Obj)
            registered(ReportDeclaration.class)
                .contributor()
                .contribute(kept.problem().element(), planned, replaced);

    assertEquals(new Report.Int(9), report.members().get("water_replaced"));
    assertEquals(new Report.Int(11), report.members().get("blocks_removed"));
  }

  @Test
  void countsASupportThatRestsOnRockAsPlaced() {
    BridgeSite ridge = BridgeSolverTest.overARidge(-9, 9);
    save(ridge, ridge.solved());

    assertEquals(
        "blocks_removed 0, supports_moved 0, supports_placed 2, supports_skipped 0, water_replaced 0",
        counts(ridge.problem().element(), replaced()));
  }

  @Test
  void countsEachSupportOnceWhetherItStandsMovedOrIsLeftOut() {
    BridgeSite kept = overAKeptStretch();
    save(kept, kept.solved());

    assertEquals(
        "blocks_removed 0, supports_moved 0, supports_placed 0, supports_skipped 4, water_replaced 0",
        counts(kept.problem().element(), replaced()));

    BridgeSite bents = BridgeSite.straight("std_bents", 40).valley(40);
    save(bents, bents.solved());

    assertEquals(
        "blocks_removed 2, supports_moved 0, supports_placed 2, supports_skipped 0, water_replaced 0",
        counts(
            bents.problem().element(),
            replaced("minecraft:stone", "minecraft:air", "minecraft:water")));
  }

  @Test
  void countsASupportThatStandsElsewhereThanItsTypeWantsItAsMoved() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.bridge.put("span", 13L);
    site.protections.add(new Box(new Position(13, 50, -3), new Position(13, 55, 3)));
    save(site, site.solved());

    assertEquals(
        "blocks_removed 0, supports_moved 1, supports_placed 1, supports_skipped 0, water_replaced 0",
        counts(site.problem().element(), replaced()));
  }

  @Test
  void refusesToLowerUntilBothSavedFilesAreThere() throws LoweringRefusal {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    Solution solution = site.solved();
    var lowerer = registered(ElementKind.class).lowerer();

    site.files.put("formation", solution.others().getFirst().data());
    var unsolved =
        assertThrows(LoweringRefusal.class, () -> lowerer.lower(site.problem().element()));
    site.files.clear();
    site.files.put("solved", solution.data());
    var halved = assertThrows(LoweringRefusal.class, () -> lowerer.lower(site.problem().element()));
    save(site, solution);

    assertEquals("missing_solution", unsolved.getMessage());
    assertEquals("missing_solution", halved.getMessage());
    assertEquals(false, lowerer.lower(site.problem().element()).isEmpty());
    assertEquals(new Name("arch"), site.problem().element().name());
  }
}
