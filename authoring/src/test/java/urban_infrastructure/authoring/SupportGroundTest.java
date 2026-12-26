package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.SupportAsk.stations;

import earthworks.authoring.NaturalGround;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSupport;

/// What an answer is to `TypeLayout`, and what the library reads of a snapshot.
class SupportGroundTest {
  private static final String BENTS =
      "supports = [ { part = leg every = 12 side = both cap = cap cap_deep = 2"
          + " footing = footing } ]";

  private static TypeCells laid(Ground ground) {
    return TypeCells.of(
        BRIDGE,
        BENTS,
        60,
        TypeDeck.section(new Name("deck_5")),
        ground,
        TypeRequest.Choices.none());
  }

  /// Ground with nothing that bears anywhere under stations 23 to 26.
  private static SupportWorld voided() {
    SupportTerrain ground = SupportTerrain.flat(54);
    return new SupportWorld() {
      @Override
      public Optional<BlockState> block(Position at) {
        return at.y() < -64
            ? Optional.of(new BlockState("minecraft:air", Map.of()))
            : ground.block(at);
      }

      @Override
      public boolean bears(Position at) {
        return (at.x() < 23 || at.x() > 26) && ground.bears(at);
      }

      @Override
      public boolean natural(Position at) {
        return ground.natural(at);
      }

      @Override
      public boolean owned(Position at) {
        return false;
      }
    };
  }

  @Test
  void layoutBuildsEverySupportOfAnAnswer() {
    var ask = SupportAsk.straight(60, voided()).bents();

    var placed = ask.placed();
    var supports = laid(Supports.ground(ask.question(), placed)).layout.line().supports();

    // Two legs for each of the four bents, none left out, and the one at 25 moved.
    assertEquals(8, supports.size());
    // The first station each covers.
    assertEquals(
        List.of(12, 12, 28, 28, 35, 35, 47, 47),
        supports.stream().map(SolvedSupport::firstStation).toList());
    assertEquals(
        List.of("", "", "no_bearing", "no_bearing", "", "", "", ""),
        supports.stream().map(SolvedSupport::reason).toList());
    assertEquals(List.of(13, 29, 35, 47), stations(placed));
  }

  @Test
  void layoutLeavesOutWhatTheAnswerLeftOut() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().keep(18, 31);

    var supports = laid(Supports.ground(ask.question(), ask.placed())).layout.line().supports();

    assertEquals(
        List.of(SolvedSupport.SKIPPED, SolvedSupport.SKIPPED),
        supports.stream()
            .filter(support -> support.planned() == 25)
            .map(SolvedSupport::outcome)
            .toList());
    assertEquals(8, supports.size());
    assertEquals(
        List.of("keep", "keep"),
        supports.stream()
            .filter(support -> support.planned() == 25)
            .map(SolvedSupport::reason)
            .toList());
  }

  private static SnapshotWorld snapshot(Predicate<Position> captured) {
    SupportTerrain ground = SupportTerrain.flat(54);
    return snapshot(captured, at -> ground.block(at).orElseThrow());
  }

  private static SnapshotWorld snapshot(
      Predicate<Position> captured, Function<Position, BlockState> blocks) {
    return (SnapshotWorld)
        Proxy.newProxyInstance(
            SnapshotWorld.class.getClassLoader(),
            new Class<?>[] {SnapshotWorld.class},
            (_, method, arguments) -> {
              assertEquals("blockState", method.getName());
              var at =
                  new Position(
                      (Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]);
              if (!captured.test(at)) {
                throw new IllegalStateException("not captured");
              }
              return blocks.apply(at);
            });
  }

  private static NaturalGround earthworks() {
    var none =
        (Setting)
            Proxy.newProxyInstance(
                Setting.class.getClassLoader(),
                new Class<?>[] {Setting.class},
                (_, method, _) ->
                    switch (method.getName()) {
                      case "has" -> false;
                      case "count" -> 0;
                      default -> throw new AssertionError(method.getName());
                    });
    var problem =
        (Problem)
            Proxy.newProxyInstance(
                Problem.class.getClassLoader(),
                new Class<?>[] {Problem.class},
                (_, method, _) -> {
                  assertEquals("setting", method.getName());
                  return none;
                });
    return NaturalGround.read(problem);
  }

  @Test
  void bearsOnEarthworksRockAlone() {
    Predicate<String> bears = SupportWorld.bearingBlocks(earthworks());

    assertEquals(
        List.of("minecraft:stone", "minecraft:deepslate", "minecraft:sandstone"),
        List.of(
                "minecraft:stone",
                "minecraft:deepslate",
                "minecraft:sandstone",
                "minecraft:dirt",
                "minecraft:gravel",
                "minecraft:cobblestone",
                "minecraft:stone_bricks",
                "minecraft:oak_log")
            .stream()
            .filter(bears)
            .toList());
  }

  @Test
  void callsWaterPlantsAndTreesNatural() {
    Predicate<String> natural = SupportWorld.naturalBlocks(earthworks());

    assertEquals(
        List.of("minecraft:dirt", "minecraft:oak_log", "minecraft:kelp", "minecraft:water"),
        List.of(
                "minecraft:dirt",
                "minecraft:oak_log",
                "minecraft:kelp",
                "minecraft:water",
                "minecraft:stone_bricks")
            .stream()
            .filter(natural)
            .toList());
  }

  @Test
  void readsASnapshot() {
    Position mine = new Position(1, 40, 0);
    var world = SupportWorld.of(snapshot(at -> at.x() < 100), earthworks(), mine::equals, -64);

    assertEquals("minecraft:stone", world.block(mine).orElseThrow().block());
    assertEquals(true, world.bears(mine));
    assertEquals(true, world.natural(mine));
    assertEquals(true, world.owned(mine));
    assertEquals(false, world.bears(new Position(1, 53, 0)));
    assertEquals(Optional.empty(), world.block(new Position(100, 40, 0)));
    assertEquals(false, world.bears(new Position(100, 40, 0)));
    assertEquals(true, world.bears(new Position(100, -65, 0)));
    assertEquals(false, world.owned(new Position(2, 40, 0)));
  }

  private static SupportWorld flatWorld() {
    return flatWorld(_ -> false);
  }

  /// A world of dirt on bedrock at its lowest height, with a shaft of air down to it at x 24 and
  /// 25.
  private static SupportWorld flatWorld(Predicate<Position> owned) {
    var blocks =
        snapshot(
            _ -> true,
            at -> {
              boolean shaft = at.x() >= 24 && at.x() <= 25;
              String name = at.y() == -64 ? "bedrock" : at.y() <= 54 && !shaft ? "dirt" : "air";
              return new BlockState("minecraft:" + name, Map.of());
            });
    return SupportWorld.of(blocks, earthworks(), owned, -64);
  }

  @Test
  void asksTheCallerNothingAboutACellBelowTheWorld() {
    // As a caller whose predicate reads the capture, which has no cell down there.
    Predicate<Position> capture =
        at -> {
          if (at.y() < -64) {
            throw new IllegalStateException("Unknown cell at " + at);
          }
          return false;
        };
    SupportWorld world = flatWorld(capture);

    var placed = SupportAsk.straight(60, world).bents().placed();

    assertEquals(List.of(13, 25, 35, 47), stations(placed));
    assertEquals(false, world.owned(new Position(0, -65, 0)));
  }

  @Test
  void standsOnTheBedrockAtTheBottomOfTheWorld() {
    var ask = SupportAsk.straight(60, flatWorld()).bents();

    var placed = ask.placed();

    assertEquals(List.of(13, 25, 35, 47), stations(placed));
    assertEquals(
        List.of(OptionalLong.of(-63), OptionalLong.of(-63)), placed.places().get(1).footings());
  }

  @Test
  void callsBedrockNaturalRock() {
    NaturalGround ground = earthworks();

    assertEquals(true, SupportWorld.bearingBlocks(ground).test("minecraft:bedrock"));
    assertEquals(true, SupportWorld.naturalBlocks(ground).test("minecraft:bedrock"));
  }
}
