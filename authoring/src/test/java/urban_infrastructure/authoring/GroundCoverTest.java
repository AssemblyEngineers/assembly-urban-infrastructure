package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Firmness;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureRoles;

/// Which snow and plants a plan takes with the blocks it takes or replaces.
final class GroundCoverTest {
  private static final Box SITE = new Box(new Position(-16, 0, -16), new Position(16, 32, 16));

  private static final BlockState AIR = block("air");

  private static final BlockState DIRT = block("dirt");

  /// The cell whose block the plan takes, and the cells around it.
  private static final Position GROUND = new Position(0, 10, 0);

  private static final Position ON = new Position(0, 11, 0);

  private static final Position UNDER = new Position(0, 9, 0);

  private static final Position WEST = new Position(-1, 10, 0);

  private final Map<Position, BlockState> world = new HashMap<>(Map.of(GROUND, block("stone")));

  private final Map<Position, BlockState> after = new HashMap<>(Map.of(GROUND, AIR));

  private final Set<Position> cleared = new HashSet<>();

  private final Set<Position> flooded = new HashSet<>();

  private final Set<Position> uncaptured = new HashSet<>();

  /// The cells whose whole state was read, which the solve records.
  private final List<Position> recorded = new ArrayList<>();

  private Set<Position> taken() {
    return GroundCover.of(snapshot(), SITE, after, _ -> true, _ -> false, _ -> false).keySet();
  }

  @Test
  void takesSnowOffABlockThatGoes() {
    world.put(ON, block("snow"));

    assertEquals(Set.of(ON), taken());
  }

  @Test
  void takesAPlantOffGroundThatIsReplacedByGroundThatWouldCarryIt() {
    world.put(ON, block("poppy"));
    after.put(GROUND, DIRT);

    assertEquals(Set.of(ON), taken());
  }

  @Test
  void keepsAPlantOnABlockThatIsSetAsItAlreadyIs() {
    world.put(GROUND, DIRT);
    world.put(ON, block("poppy"));
    after.put(GROUND, DIRT);

    assertEquals(Set.of(), taken());
  }

  @Test
  void keepsSnowOnABlockThatDiffersOnlyInWhatTheGameSetsFromAround() {
    world.put(GROUND, block("grass_block", "snowy", "true"));
    world.put(ON, block("snow"));
    after.put(GROUND, block("grass_block", "snowy", "false"));

    assertEquals(Set.of(), taken());
  }

  @Test
  void takesSnowOffABlockThatIsTurned() {
    world.put(GROUND, block("oak_log", "axis", "y"));
    world.put(ON, block("snow"));
    after.put(GROUND, block("oak_log", "axis", "x"));

    assertEquals(Set.of(ON), taken());
  }

  @Test
  void keepsBuiltBlocksOnABlockThatGoes() {
    for (String built : List.of("torch", "rail", "oak_fence", "flower_pot", "oak_sign")) {
      world.put(ON, block(built));

      assertEquals(Set.of(), taken(), built);
    }
  }

  @Test
  void takesAStackFromItsFootUp() {
    var second = new Position(0, 12, 0);
    for (String stacked : List.of("cactus", "bamboo", "sugar_cane", "tall_grass")) {
      world.put(ON, block(stacked, "half", "lower"));
      world.put(second, block(stacked, "half", "upper"));

      assertEquals(Set.of(ON, second), taken(), stacked);
    }
  }

  @Test
  void takesKelpAndSeagrassOffASeabedThatGoes() {
    var second = new Position(0, 12, 0);
    world.put(ON, block("kelp_plant"));
    world.put(second, block("kelp"));
    assertEquals(Set.of(ON, second), taken());

    world.put(ON, block("tall_seagrass", "half", "lower"));
    world.put(second, block("tall_seagrass", "half", "upper"));
    assertEquals(Set.of(ON, second), taken());
  }

  @Test
  void takesHangingPlantsFromUnderABlockThatGoesAndDownTheirChain() {
    var lower = new Position(0, 8, 0);
    world.put(UNDER, block("cave_vines_plant"));
    world.put(lower, block("cave_vines"));
    assertEquals(Set.of(UNDER, lower), taken());

    for (String hanging : List.of("hanging_roots", "spore_blossom")) {
      world.put(UNDER, block(hanging));
      world.put(lower, AIR);

      assertEquals(Set.of(UNDER), taken(), hanging);
    }
  }

  @Test
  void keepsSnowUnderABlockThatGoesAndAHangingPlantOverIt() {
    world.put(UNDER, block("snow"));
    world.put(ON, block("hanging_roots"));

    assertEquals(Set.of(), taken());
  }

  @Test
  void takesAVineBesideABlockThatIsEmptied() {
    world.put(WEST, block("vine", "east", "true"));

    assertEquals(Set.of(WEST), taken());
  }

  @Test
  void keepsAVineBesideACellThatGetsGround() {
    world.put(WEST, block("vine", "east", "true"));
    after.put(GROUND, DIRT);

    assertEquals(Set.of(), taken());
  }

  @Test
  void keepsAVineThatDoesNotFaceTheBlockThatGoes() {
    world.put(WEST, block("vine", "west", "true"));

    assertEquals(Set.of(), taken());
  }

  @Test
  void takesAVineBesideABlockThatGivesWayToWater() {
    world.put(WEST, block("vine", "east", "true"));
    after.put(GROUND, block("water"));

    assertEquals(Set.of(WEST), taken());
  }

  @Test
  void takesAVineWhoseOtherFaceHasOnlyAVineBehindIt() {
    var north = new Position(-1, 10, -1);
    world.put(WEST, block("vine", "east", "true", "north", "true"));
    world.put(north, block("vine", "down", "true"));

    assertEquals(Set.of(WEST), taken());
  }

  @Test
  void keepsAVineThatAVineOverItStillHolds() {
    var over = new Position(-1, 11, 0);
    var behind = new Position(0, 11, 0);
    world.put(WEST, block("vine", "east", "true"));
    world.put(over, block("vine", "east", "true"));
    world.put(behind, block("stone"));

    assertEquals(Set.of(), taken());
  }

  @Test
  void takesAVineOnTwoFacesOnlyWithTheLastOfThem() {
    var north = new Position(-1, 10, -1);
    world.put(WEST, block("vine", "east", "true", "north", "true"));
    world.put(north, block("stone"));
    assertEquals(Set.of(), taken());

    after.put(north, AIR);
    assertEquals(Set.of(WEST), taken());
  }

  @Test
  void takesTheVinesThatHungFromAVineThatGoes() {
    var lower = new Position(-1, 9, 0);
    var lowest = new Position(-1, 8, 0);
    for (Position at : List.of(WEST, lower, lowest)) {
      world.put(at, block("vine", "east", "true"));
    }

    assertEquals(Set.of(WEST, lower, lowest), taken());
  }

  @Test
  void keepsAHangingVineWhoseOwnBlockStays() {
    var lower = new Position(-1, 9, 0);
    world.put(WEST, block("vine", "east", "true"));
    world.put(lower, block("vine", "east", "true"));
    world.put(new Position(0, 9, 0), block("stone"));

    assertEquals(Set.of(WEST), taken());
  }

  @Test
  void takesAVineThatHangsOnTheBlockOverItWhateverIsPutThere() {
    world.put(UNDER, block("vine", "up", "true"));
    after.put(GROUND, DIRT);

    assertEquals(Set.of(UNDER), taken());
  }

  @Test
  void takesLichenOnOneFaceWhateverIsPutThere() {
    world.put(WEST, block("glow_lichen", "east", "true"));
    after.put(GROUND, DIRT);

    assertEquals(Set.of(WEST), taken());
  }

  @Test
  void takesLichenOnTwoFacesOnlyWithBothOfThem() {
    var below = new Position(-1, 9, 0);
    world.put(WEST, block("glow_lichen", "east", "true", "down", "true"));
    world.put(below, block("stone"));
    assertEquals(Set.of(), taken());

    after.put(below, AIR);
    assertEquals(Set.of(WEST), taken());
  }

  @Test
  void takesWhatLiesOnAPlantThatGoes() {
    var side = new Position(-1, 11, 0);
    world.put(ON, block("azalea"));
    world.put(side, block("vine", "east", "true"));

    assertEquals(Set.of(ON, side), taken());
  }

  @Test
  void keepsALilyPadOnACellThatIsFloodedBackWithItsWater() {
    world.put(GROUND, block("water", "level", "0"));
    world.put(ON, block("lily_pad"));

    Map<Position, SolvedCell> cells = applied(Map.of(), Set.of(GROUND));

    assertEquals(Set.of(GROUND), cells.keySet());
  }

  @Test
  void leavesAPlantThatThePlanSetsItself() {
    world.put(ON, block("snow"));

    Map<Position, SolvedCell> cells = applied(Map.of(ON, block("snow")), Set.of());

    assertEquals(Set.of(GROUND), cells.keySet());
  }

  @Test
  void writesAndCountsTheWaterThatAPlantLeaves() {
    world.put(ON, block("seagrass"));

    Map<Position, SolvedCell> cells = applied(Map.of(), Set.of());

    assertEquals("minecraft:water", cells.get(ON).part().content().block());
    assertEquals(List.of(Set.of(ON), Set.of(ON)), List.of(cleared, flooded));
  }

  @Test
  void takesWhatGrowsByItself() {
    for (String growth :
        List.of(
            "crimson_fungus",
            "crimson_roots",
            "frogspawn",
            "nether_sprouts",
            "warped_fungus",
            "warped_roots",
            "wither_rose")) {
      world.put(ON, block(growth));

      assertEquals(Set.of(ON), taken(), growth);
    }
  }

  @Test
  void takesAPropaguleThatStandsOnABlockThatGoesOrHangsUnderOne() {
    world.put(ON, block("mangrove_propagule", "hanging", "false"));
    world.put(UNDER, block("mangrove_propagule", "hanging", "true"));

    assertEquals(Set.of(ON, UNDER), taken());
  }

  @Test
  void keepsAPropaguleThatHangsOverABlockThatGoesAndOneThatStandsUnderIt() {
    world.put(ON, block("mangrove_propagule", "hanging", "true"));
    world.put(UNDER, block("mangrove_propagule", "hanging", "false"));

    assertEquals(Set.of(), taken());
  }

  @Test
  void takesASculkVeinByItsFaces() {
    var north = new Position(-1, 10, -1);
    world.put(ON, block("sculk_vein", "down", "true"));
    world.put(WEST, block("sculk_vein", "east", "true", "north", "true"));
    world.put(north, block("stone"));

    assertEquals(Set.of(ON), taken());
  }

  @Test
  void takesACoverOffTheElementsOwnBlockThoughItIsInAKeepBox() {
    world.put(ON, block("cactus"));
    var over = new Position(0, 12, 0);
    world.put(over, block("cactus"));

    Map<Position, SolvedCell> cells =
        applied(boxed(List.of(new Box(ON, over)), List.of()), _ -> true);

    assertEquals(Set.of(GROUND, ON, over), cells.keySet());
  }

  @Test
  void leavesCoverInAKeepBoxBesideACellThatIsOnlyWritten() {
    world.put(ON, block("snow"));

    Map<Position, SolvedCell> cells =
        applied(boxed(List.of(new Box(ON, ON)), List.of()), _ -> false);

    assertEquals(Set.of(GROUND), cells.keySet());
  }

  @Test
  void leavesCoverInAKeepBoxOverABlockThatTheElementReplaces() {
    world.put(ON, block("snow"));
    var cells = new HashMap<Position, SolvedCell>();

    take(
        cells,
        Map.of(GROUND, DIRT),
        Set.of(),
        boxed(List.of(new Box(ON, ON)), List.of()),
        _ -> true);

    assertEquals(Set.of(), cells.keySet());
  }

  @Test
  void leavesCoverInAProtectionThoughTheElementsOwnBlockGoes() {
    world.put(ON, block("snow"));

    Map<Position, SolvedCell> cells =
        applied(boxed(List.of(), List.of(new Box(ON, ON))), _ -> true);

    assertEquals(Set.of(GROUND), cells.keySet());
  }

  @Test
  void leavesTheGroundThatIsGivenBackWhereAPlantStands() {
    world.put(ON, block("short_grass"));
    Part dirt = Part.earth(StructureRoles.GROUND, "ground", DIRT, Firmness.YIELDING);
    var cells = new HashMap<>(Map.of(GROUND, new SolvedCell(GROUND, world.get(GROUND), null)));
    cells.put(ON, new SolvedCell(ON, world.get(ON), dirt));

    take(cells, Map.of(), Set.of(), boxed(List.of(), List.of()), _ -> false);

    assertEquals(dirt, cells.get(ON).part());
  }

  @Test
  void keepsAVineThatMayHaveABlockInACellThatWasNotCaptured() {
    var north = new Position(-1, 10, -1);
    world.put(WEST, block("vine", "east", "true", "north", "true"));
    uncaptured.add(north);

    assertEquals(Set.of(), taken());
  }

  @Test
  void leavesWhatSomebodyElseSeesTo() {
    world.put(ON, block("snow"));

    var cover =
        GroundCover.of(snapshot(), SITE, after, at -> !at.equals(ON), _ -> false, _ -> false);

    assertEquals(Set.of(), cover.keySet());
  }

  @Test
  void takesNothingOutsideTheSite() {
    var top = new Position(0, 32, 0);
    world.put(top, block("stone"));
    world.put(new Position(0, 33, 0), block("snow"));
    after.clear();
    after.put(top, AIR);

    assertEquals(Set.of(), taken());
  }

  @Test
  void recordsNoReadOfABlockThatIsNoPlant() {
    world.put(ON, block("oak_fence"));
    world.put(WEST, block("poppy"));
    world.put(UNDER, block("snow"));

    taken();

    assertEquals(List.of(), recorded);
  }

  /// The cells of a plan that empties the ground, once the plants on what it writes are taken.
  private Map<Position, SolvedCell> applied(Map<Position, BlockState> set, Set<Position> water) {
    var cells = new HashMap<>(Map.of(GROUND, new SolvedCell(GROUND, world.get(GROUND), null)));
    take(cells, set, water, boxed(List.of(), List.of()), _ -> false);
    return cells;
  }

  private Map<Position, SolvedCell> applied(KeepOut keepOut, Predicate<Position> own) {
    var cells = new HashMap<>(Map.of(GROUND, new SolvedCell(GROUND, world.get(GROUND), null)));
    take(cells, Map.of(), Set.of(), keepOut, own);
    return cells;
  }

  private void take(
      Map<Position, SolvedCell> cells,
      Map<Position, BlockState> set,
      Set<Position> water,
      KeepOut keepOut,
      Predicate<Position> own) {
    Problem problem =
        (Problem)
            Proxy.newProxyInstance(
                Problem.class.getClassLoader(),
                new Class<?>[] {Problem.class},
                (_, method, _) ->
                    switch (method.getName()) {
                      case "world" -> snapshot();
                      case "bounds" -> SITE;
                      default -> throw new AssertionError(method.getName());
                    });
    GroundCover.take(problem, set, cells, water, _ -> false, keepOut, own, cleared, flooded);
  }

  private static KeepOut boxed(List<Box> keep, List<Box> protections) {
    return new KeepOut(new Name("test"), keep, protections);
  }

  private static BlockState block(String id, String... properties) {
    var values = new HashMap<String, String>();
    for (int i = 0; i < properties.length; i += 2) {
      values.put(properties[i], properties[i + 1]);
    }
    return new BlockState("minecraft:" + id, values);
  }

  private SnapshotWorld snapshot() {
    return (SnapshotWorld)
        Proxy.newProxyInstance(
            SnapshotWorld.class.getClassLoader(),
            new Class<?>[] {SnapshotWorld.class},
            (_, method, arguments) -> {
              var at =
                  new Position(
                      (Integer) arguments[0], (Integer) arguments[1], (Integer) arguments[2]);
              if (uncaptured.contains(at)) {
                throw new IllegalStateException("not captured");
              }
              BlockState state = world.getOrDefault(at, AIR);
              return switch (method.getName()) {
                case "block" -> state.block();
                case "blockState" -> {
                  recorded.add(at);
                  yield state;
                }
                default -> throw new AssertionError(method.getName());
              };
            });
  }
}
